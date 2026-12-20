package com.fluxengine.engine

import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Test-only dispatcher with full control over Range behavior (§20 fault
 * injection): honor/ignore ranges, If-Range version changes, one-shot
 * truncation at the Nth request, forced 416, per-response throttling.
 */
class RangeDispatcher(
    initialData: ByteArray,
    etagInitial: String? = "\"v1\"",
    /** When false every request gets a full 200 body (Range ignored). */
    private val honorRanges: Boolean = true,
    /** Absolute 1-based request number whose range body is cut in half (one shot). */
    private val truncateAtRequest: Int = -1,
    /** Force 416 for any ranged request (plain GETs still get a full body). */
    private val force416OnRange: Boolean = false,
    /** Switch data/etag when the request counter reaches [switchAfterRequest]. */
    private val switchAfterRequest: Int = Int.MAX_VALUE,
    private val nextData: ByteArray? = null,
    private val nextEtag: String? = null,
    /** Throttle every response body: [throttleBytes] per [throttlePeriodMs]. */
    private val throttleBytes: Long = 0,
    private val throttlePeriodMs: Long = 0,
    /** Answer the first N requests with [failCode] (transient fault, §20). */
    private val failUntilRequest: Int = -1,
    private val failCode: Int = 503,
    /**
     * Fail (with [failCode]) only requests whose 1-based number is in this
     * range — lets tests inject worker-level faults while the probe passes.
     */
    private val failRange: IntRange? = null,
) : Dispatcher() {

    @Volatile var data: ByteArray = initialData
    @Volatile var etag: String? = etagInitial
    private val requestCount = AtomicInteger(0)
    private val truncated = AtomicInteger(0)
    private val rangesSeen = java.util.concurrent.CopyOnWriteArrayList<String>()
    private val codesSeen = java.util.concurrent.CopyOnWriteArrayList<Int>()

    fun requestCount(): Int = requestCount.get()

    /** Every `Range` header the server has seen, in order (test assertions). */
    fun requestedRanges(): List<String> = rangesSeen.toList()

    /** Every response code served, in order (test assertions). */
    fun responseCodes(): List<Int> = codesSeen.toList()

    override fun dispatch(request: RecordedRequest): MockResponse {
        val n = requestCount.incrementAndGet()

        // Deterministic mid-download version switch (§08 never mix versions).
        if (n >= switchAfterRequest && nextData != null) {
            data = nextData
            etag = nextEtag
        }

        // Transient fault window: fail requests 1..N (or exactly the
        // configured range) before serving normally.
        val failing = (failUntilRequest >= 1 && n <= failUntilRequest) ||
            (failRange != null && n in failRange)
        if (failing) {
            val fail = MockResponse().setResponseCode(failCode)
            // Non-zero Retry-After: OkHttp transparently re-issues requests
            // whose Retry-After is exactly "0" (followUpRequest), which would
            // swallow the fault before FLUX's own RetryPolicy can see it.
            if (failCode == 429 || failCode == 503) fail.setHeader("Retry-After", "1")
            codesSeen.add(failCode)
            return fail
        }

        val range = request.getHeader("Range")
        if (range != null) rangesSeen.add(range)

        if (!honorRanges || range == null) {
            return fullResponse().also { codesSeen.add(200) }
        }
        if (force416OnRange) {
            codesSeen.add(416)
            return MockResponse()
                .setResponseCode(416)
                .setHeader("Content-Range", "bytes */${data.size}")
        }

        // If-Range version check: mismatch → full 200 (resource changed).
        val ifRange = request.getHeader("If-Range")
        if (ifRange != null && etag != null && ifRange != etag) {
            return fullResponse().also { codesSeen.add(200) }
        }

        val m = Regex("""bytes=(\d+)-(\d+)""").find(range)
            ?: return MockResponse().setResponseCode(400)
        val start = m.groupValues[1].toLong()
        val endIncl = m.groupValues[2].toLong()
        if (start >= data.size || start > endIncl) {
            codesSeen.add(416)
            return MockResponse()
                .setResponseCode(416)
                .setHeader("Content-Range", "bytes */${data.size}")
        }
        val promisedEnd = minOf(endIncl, data.size - 1L)
        val promisedLen = (promisedEnd - start + 1).toInt()
        var bodyLen = promisedLen

        // One-shot truncation: body shorter than the PROMISED Content-Range
        // (worker validates bounds fine, then hits premature end-of-body →
        // IOException → coordinated requeue of the remainder).
        if (n == truncateAtRequest && truncated.compareAndSet(0, 1)) {
            bodyLen = (promisedLen / 2).coerceAtLeast(1)
        }

        val body = Buffer().write(data, start.toInt(), bodyLen)
        val resp = MockResponse()
            .setResponseCode(206)
            // Always claim the full promised range — even when the body is cut.
            .setHeader("Content-Range", "bytes $start-$promisedEnd/${data.size}")
            .setHeader("Accept-Ranges", "bytes")
            .setBody(body)
        etag?.let { resp.setHeader("ETag", it) }
        applyThrottle(resp)
        codesSeen.add(206)
        return resp
    }

    private fun fullResponse(): MockResponse {
        val resp = MockResponse()
            .setBody(Buffer().write(data))
            .setHeader("Accept-Ranges", "bytes")
        etag?.let { resp.setHeader("ETag", it) }
        applyThrottle(resp)
        return resp
    }

    private fun applyThrottle(resp: MockResponse) {
        if (throttleBytes > 0 && throttlePeriodMs > 0) {
            resp.throttleBody(
                throttleBytes, throttlePeriodMs, TimeUnit.MILLISECONDS
            )
        }
    }
}
