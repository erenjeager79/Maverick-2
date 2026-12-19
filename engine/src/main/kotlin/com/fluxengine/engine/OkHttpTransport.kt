package com.fluxengine.engine

import kotlinx.coroutines.Job
import okhttp3.Call
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * OkHttp-backed [HttpTransport] (spec §07).
 *
 * - Manual redirects with safe limit and cross-origin credential stripping
 *   (moved here from SingleStreamDownloader in checkpoint C — one redirect
 *   implementation for all transports).
 * - `Accept-Encoding: identity` always (byte accounting + stored-entity hash).
 * - Cancellation: [job] completion aborts the in-flight [Call] so blocking
 *   reads return immediately (§17).
 */
class OkHttpTransport(
    private val client: OkHttpClient = DEFAULT_CLIENT,
) : HttpTransport {

    companion object {
        /** Safe redirect limit (§06). */
        const val MAX_REDIRECTS = 10

        private val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)

        private val SENSITIVE_HEADERS = setOf(
            "authorization", "cookie", "proxy-authorization"
        )

        val DEFAULT_CLIENT: OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .followRedirects(false) // manual: limits + header hygiene (§06)
            .followSslRedirects(false)
            .build()

        private fun sameOrigin(a: HttpUrl, b: HttpUrl): Boolean =
            a.scheme == b.scheme && a.host == b.host && a.port == b.port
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

        // One registration for the whole redirect chain: always cancel the
        // call that is currently in flight.
        var currentCall: Call? = null
        val cancelHandle = job?.invokeOnCompletion { currentCall?.cancel() }

        try {
            while (true) {
                val builder = Request.Builder()
                    .url(current)
                    .header("Accept-Encoding", "identity")
                for ((name, value) in headers) {
                    if (!sameOrigin(original, current) &&
                        name.lowercase(Locale.US) in SENSITIVE_HEADERS
                    ) {
                        continue // never forward credentials cross-origin (§06)
                    }
                    builder.header(name, value)
                }
                if (rangeInclusive != null) {
                    builder.header(
                        "Range",
                        "bytes=${rangeInclusive.first}-${rangeInclusive.last}"
                    )
                }

                val call = client.newCall(builder.build())
                currentCall = call
                val response: Response = call.execute()

                if (response.code in REDIRECT_CODES) {
                    val location = response.header("Location")
                    if (location == null) {
                        return wrap(response, redirects, cancelHandle)
                    }
                    response.close()
                    redirects++
                    if (redirects > MAX_REDIRECTS) {
                        cancelHandle?.dispose()
                        throw IOException(
                            "Too many redirects (limit $MAX_REDIRECTS)"
                        )
                    }
                    val resolved = current.resolve(location)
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
                return wrap(response, redirects, cancelHandle)
            }
        } catch (e: Throwable) {
            cancelHandle?.dispose()
            throw e
        }
    }

    private fun wrap(
        response: Response,
        redirects: Int,
        cancelHandle: kotlinx.coroutines.DisposableHandle?,
    ): TransportResponse {
        val multimap = response.headers.toMultimap()
            .mapValues { (_, values) -> values.joinToString(", ") }
        return TransportResponse(
            code = response.code,
            message = response.message,
            rawHeaders = multimap,
            body = response.body.byteStream(),
            finalUrl = response.request.url.toString(),
            redirects = redirects,
            onClosed = {
                cancelHandle?.dispose()
                runCatching { response.close() }
            },
        )
    }
}
