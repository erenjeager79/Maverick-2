package com.fluxengine.app.transport

import com.fluxengine.engine.CronetBodyStream
import com.fluxengine.engine.HttpTransport
import com.fluxengine.engine.TransportResponse
import kotlinx.coroutines.Job
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.chromium.net.CronetEngine
import org.chromium.net.CronetException
import org.chromium.net.UrlRequest
import org.chromium.net.UrlResponseInfo
import java.io.IOException
import java.nio.ByteBuffer
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Cronet-backed [HttpTransport] (spec §07 + §16, checkpoint G).
 *
 *  - **No mid-response transport switching**: FluxApp swaps transports
 *    only while idle; a download keeps the transport it started with (§16).
 *  - **Manual redirects** identical to `OkHttpTransport`: Cronet's
 *    `onRedirectReceived` cancels the request and hands Location back to
 *    this loop, so redirect limit, scheme checks and cross-origin
 *    sensitive-header stripping behave the same on both transports (§16
 *    equivalence).
 *  - **Streaming + backpressure** via [CronetBodyStream]: one async read in
 *    flight; the next is issued only when the queue reports room (§07 —
 *    never buffer whole files).
 *  - **Timeouts**: Cronet exposes no per-request timeout, so headers wait
 *    and body reads enforce the same 30 s bounds as the OkHttp client.
 *  - **Cancellation**: [job] completion cancels the in-flight UrlRequest;
 *    blocked reads fail immediately (§17).
 *  - `Accept-Encoding: identity` always — byte accounting stays honest
 *    (Cronet does not transparently decompress).
 *
 * HTTP/2 and HTTP/3 (QUIC) are enabled on the engine builder. Actual
 * HTTP/3 performance needs an on-device benchmark against an h3 endpoint
 * and stays UNVERIFIED until then (§16/§25).
 */
class CronetTransport(
    private val engine: CronetEngine,
    private val maxRedirects: Int = MAX_REDIRECTS,
    private val headersTimeoutMs: Long = 30_000,
) : HttpTransport {

    companion object {
        /** Safe redirect limit — same as OkHttpTransport (§06). */
        const val MAX_REDIRECTS = 10
        private const val BODY_CHUNKS_IN_FLIGHT = 4
        private val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)
        private val SENSITIVE_HEADERS =
            setOf("authorization", "cookie", "proxy-authorization")
    }

    override fun execute(
        url: String,
        headers: Map<String, String>,
        rangeInclusive: LongRange?,
        job: Job?,
    ): TransportResponse {
        val original = url.toHttpUrl()
        var current = original
        var redirects = 0

        var currentRequest: UrlRequest? = null
        val cancelHandle = job?.invokeOnCompletion { currentRequest?.cancel() }

        try {
            while (true) {
                val attempt = startAttempt(original, current, headers, rangeInclusive, job)
                currentRequest = attempt.request

                when (val result = attempt.await(headersTimeoutMs)) {
                    is Result.Redirected -> {
                        if (result.code in REDIRECT_CODES) {
                            redirects++
                            if (redirects > maxRedirects) {
                                cancelHandle?.dispose()
                                throw IOException("Too many redirects (limit $maxRedirects)")
                            }
                            val resolved = current.resolve(result.location)
                                ?: run {
                                    cancelHandle?.dispose()
                                    throw IOException("Unresolvable redirect location")
                                }
                            if (!resolved.scheme.startsWith("http")) {
                                cancelHandle?.dispose()
                                throw IOException("Redirected to unsupported scheme")
                            }
                            current = resolved
                            continue
                        }
                        // Redirect location without a redirect code: surface
                        // as a plain response (mirrors OkHttpTransport).
                        return attempt.respond(
                            result.code, result.headers, current, redirects, cancelHandle,
                        )
                    }
                    is Result.Responded -> {
                        return attempt.respond(
                            result.code, result.headers, current, redirects, cancelHandle,
                        )
                    }
                }
            }
        } catch (e: Throwable) {
            cancelHandle?.dispose()
            throw e
        }
    }

    private fun startAttempt(
        original: HttpUrl,
        current: HttpUrl,
        headers: Map<String, String>,
        rangeInclusive: LongRange?,
        job: Job?,
    ): Attempt {
        val requestHeaders = LinkedHashMap<String, String>()
        requestHeaders["Accept-Encoding"] = "identity"
        val crossOrigin = originKey(original) != originKey(current)
        for ((name, value) in headers) {
            // Never forward credentials cross-origin (§06) — same rule as
            // OkHttpTransport.
            if (crossOrigin && name.lowercase(Locale.US) in SENSITIVE_HEADERS) continue
            requestHeaders[name] = value
        }
        if (rangeInclusive != null) {
            requestHeaders["Range"] =
                "bytes=${rangeInclusive.first}-${rangeInclusive.last}"
        }

        val attempt = Attempt(CronetBodyStream(capacity = BODY_CHUNKS_IN_FLIGHT))
        val readInFlight = AtomicBoolean(false)
        val finished = AtomicBoolean(false)
        val buffer = ByteBuffer.allocateDirect(64 * 1024)

        fun issueRead(request: UrlRequest) {
            if (finished.get()) return
            if (readInFlight.compareAndSet(false, true)) {
                buffer.clear()
                runCatching { request.read(buffer) }
                    .onFailure {
                        readInFlight.set(false)
                        attempt.stream.onError(it)
                    }
            }
        }

        // Persistent re-arm hook, installed BEFORE the request starts so a
        // consumer that drains a chunk before the first onReadCompleted
        // returns can never lose the signal (race-free backpressure).
        attempt.stream.onConsumed = {
            if (!finished.get() && attempt.stream.hasRoom() &&
                readInFlight.compareAndSet(false, true)
            ) {
                val req = attempt.request
                if (req == null) {
                    readInFlight.set(false)
                } else {
                    buffer.clear()
                    runCatching { req.read(buffer) }
                        .onFailure {
                            readInFlight.set(false)
                            attempt.stream.onError(it)
                        }
                }
            }
        }

        val callback = object : UrlRequest.Callback() {

            override fun onRedirectReceived(
                request: UrlRequest,
                info: UrlResponseInfo,
                newLocationUrl: String,
            ) {
                attempt.redirectLocation = newLocationUrl
                attempt.redirectCode = info.httpStatusCode
                attempt.redirectHeaders = headerMap(info)
                // Cancel here; the outer loop re-issues with clean headers —
                // identical redirect policy to OkHttpTransport (§06/§16).
                request.cancel()
                attempt.latch.countDown()
            }

            override fun onResponseStarted(request: UrlRequest, info: UrlResponseInfo) {
                attempt.code = info.httpStatusCode
                attempt.headers = headerMap(info)
                attempt.latch.countDown()
                issueRead(request)
            }

            override fun onReadCompleted(
                request: UrlRequest,
                info: UrlResponseInfo,
                bytesRead: ByteBuffer,
            ) {
                bytesRead.flip()
                val chunk = ByteArray(bytesRead.remaining())
                bytesRead.get(chunk)
                bytesRead.clear()
                if (attempt.stream.onChunk(chunk) && attempt.stream.hasRoom()) {
                    issueRead(request)
                }
                // Queue full: the persistent onConsumed hook (installed at
                // attempt start) re-arms the read once the consumer drains.
            }

            override fun onSucceeded(request: UrlRequest, info: UrlResponseInfo) {
                finished.set(true)
                attempt.stream.onConsumed = null
                attempt.stream.onEnd()
                attempt.latch.countDown()
            }

            override fun onFailed(
                request: UrlRequest,
                info: UrlResponseInfo?,
                error: CronetException,
            ) {
                finished.set(true)
                attempt.stream.onConsumed = null
                attempt.failure = error
                attempt.stream.onError(error)
                attempt.latch.countDown()
            }

            override fun onCanceled(request: UrlRequest, info: UrlResponseInfo?) {
                finished.set(true)
                attempt.stream.onConsumed = null
                // A cancel issued by onRedirectReceived is not a failure —
                // the redirect fields win in await().
                if (attempt.redirectLocation == null && attempt.code < 0) {
                    attempt.failure = IOException("request cancelled")
                    attempt.stream.onError(IOException("request cancelled"))
                }
                attempt.latch.countDown()
            }

        }

        val builder = engine
            .newUrlRequestBuilder(current.toString(), callback, null)
            .setHttpMethod("GET")
        for ((name, value) in requestHeaders) {
            builder.addHeader(name, value) // Cronet API: addHeader, not setRequestHeaders
        }
        val request = builder.build()
        attempt.request = request
        job?.invokeOnCompletion { runCatching { request.cancel() } }
        request.start()
        return attempt
    }

    private fun headerMap(info: UrlResponseInfo): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        for ((name, value) in info.allHeaders) {
            out[name.lowercase(Locale.US)] = value.joinToString(", ")
        }
        return out
    }

    private fun originKey(url: HttpUrl): String =
        "${url.scheme}://${url.host}:${url.port}"

    /** One HTTP exchange attempt: headers latch + streamed body. */
    private inner class Attempt(
        val stream: CronetBodyStream,
    ) {
        val latch = CountDownLatch(1)

        @Volatile var request: UrlRequest? = null
        @Volatile var code: Int = -1
        @Volatile var headers: Map<String, String> = emptyMap()
        @Volatile var redirectLocation: String? = null
        @Volatile var redirectCode: Int = -1
        @Volatile var redirectHeaders: Map<String, String> = emptyMap()
        @Volatile var failure: Throwable? = null

        fun await(timeoutMs: Long): Result {
            if (!latch.await(timeoutMs, TimeUnit.MILLISECONDS)) {
                runCatching { request?.cancel() }
                throw IOException("timed out after ${timeoutMs}ms waiting for response headers")
            }
            redirectLocation?.let { loc ->
                return Result.Redirected(loc, redirectCode, redirectHeaders)
            }
            failure?.let { throw it }
            if (code < 0) throw IOException("request ended without a response")
            return Result.Responded(code, headers)
        }

        fun respond(
            code: Int,
            headers: Map<String, String>,
            finalUrl: HttpUrl,
            redirects: Int,
            cancelHandle: kotlinx.coroutines.DisposableHandle?,
        ): TransportResponse = TransportResponse(
            code = code,
            message = "", // Cronet exposes no reason phrase (never fabricate)
            rawHeaders = headers,
            body = stream,
            finalUrl = finalUrl.toString(),
            redirects = redirects,
            onClosed = {
                cancelHandle?.dispose()
                runCatching { request?.cancel() }
            },
        )
    }
}

/** Result of one attempt: a redirect to follow, or a final response. */
private sealed class Result {
    data class Redirected(
        val location: String,
        val code: Int,
        val headers: Map<String, String>,
    ) : Result()

    data class Responded(
        val code: Int,
        val headers: Map<String, String>,
    ) : Result()
}
