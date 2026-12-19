package com.fluxengine.engine

import kotlinx.coroutines.Job
import java.io.Closeable
import java.io.InputStream
import java.util.Locale

/**
 * One HTTP exchange (spec §07 FLUX TRANSPORT). Caller MUST [close] it —
 * closing releases the body stream, the underlying call and the
 * cancellation registration.
 */
class TransportResponse(
    val code: Int,
    val message: String,
    rawHeaders: Map<String, String>,
    /** Response body stream (empty for bodies-less responses). */
    val body: InputStream,
    /** Final URL after redirects. */
    val finalUrl: String,
    /** Redirects followed to reach this response. */
    val redirects: Int,
    private val onClosed: () -> Unit = {},
) : Closeable {

    private val normalized: Map<String, String> =
        rawHeaders.mapKeys { it.key.lowercase(Locale.US) }

    fun header(name: String): String? = normalized[name.lowercase(Locale.US)]

    val headers: Map<String, String> get() = normalized

    val isSuccess: Boolean get() = code in 200..299

    private var closed = false

    override fun close() {
        if (closed) return
        closed = true
        runCatching { body.close() }
        runCatching { onClosed() }
    }
}

/**
 * Transport abstraction (spec §07): OkHttp first, Cronet later (G) without
 * touching scheduler/storage/recovery. Implementations are blocking and must
 * be called off the main thread.
 */
interface HttpTransport {
    /**
     * Executes a GET.
     *
     * @param headers extra request headers (sensitive ones are stripped on
     *   cross-origin redirects by the implementation).
     * @param rangeInclusive HTTP byte range as inclusive bounds; null = plain GET.
     * @param job when this job completes (user cancel/scope end), the
     *   underlying call is aborted so blocking reads return immediately.
     */
    fun execute(
        url: String,
        headers: Map<String, String> = emptyMap(),
        rangeInclusive: LongRange? = null,
        job: Job? = null,
    ): TransportResponse
}

/** Parsed `Content-Range: bytes start-end/total` (`total` null = `*`). */
data class ContentRangeValue(
    val start: Long,
    val endInclusive: Long,
    val total: Long?,
)

object ContentRangeParser {
    private val PATTERN = Regex(
        """bytes\s+(\d+)-(\d+)/(\d+|\*)""", RegexOption.IGNORE_CASE
    )

    fun parse(header: String?): ContentRangeValue? {
        if (header == null) return null
        val m = PATTERN.find(header) ?: return null
        val start = m.groupValues[1].toLongOrNull() ?: return null
        val end = m.groupValues[2].toLongOrNull() ?: return null
        val totalRaw = m.groupValues[3]
        val total = if (totalRaw == "*") null else totalRaw.toLongOrNull()
        if (end < start) return null
        if (total != null && end >= total) return null // out-of-bounds claim
        return ContentRangeValue(start, end, total)
    }
}
