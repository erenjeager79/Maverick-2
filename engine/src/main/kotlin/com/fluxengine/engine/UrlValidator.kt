package com.fluxengine.engine

import java.net.URLDecoder
import java.nio.charset.StandardCharsets

/**
 * URL and filename helpers (spec §06). Checkpoint A covers validation,
 * decoding and sanitization; Content-Disposition and conflict resolution
 * arrive with Checkpoint B (FLUX RESOLVE).
 */
object UrlValidator {

    /** Only direct http/https URLs are accepted. Returns true when usable. */
    fun isValidDirectUrl(raw: String): Boolean {
        val url = raw.trim()
        if (url.isEmpty() || url.length > 8192) return false
        if (!url.startsWith("http://", ignoreCase = true) &&
            !url.startsWith("https://", ignoreCase = true)
        ) return false
        // Must have a host: "http://" alone or "http://foo" without scheme body is rejected.
        val withoutScheme = url.substringAfter("://")
        val host = withoutScheme.substringBefore('/').substringBefore('?').substringBefore('#')
        return host.isNotBlank() && !host.contains(' ')
    }

    /**
     * Best-effort filename from the URL path. Strips query/fragment, decodes
     * percent-encoding, sanitizes path traversal and illegal characters.
     * Never returns blank; falls back to [fallback].
     */
    fun fileNameFromUrl(raw: String, fallback: String = "download"): String {
        val noQuery = raw.trim().substringBefore('?').substringBefore('#')
        // Strip scheme, then only consider what follows the first '/' as the
        // path — otherwise "https://example.com" yields the host as filename
        // (defect caught by UrlValidatorTest).
        val afterScheme = noQuery.substringAfter("://", missingDelimiterValue = "")
        val path = if (afterScheme.contains('/')) afterScheme.substringAfter('/') else ""
        val lastSegment = path.substringAfterLast('/')
        val decoded = try {
            URLDecoder.decode(lastSegment, StandardCharsets.UTF_8.name())
        } catch (_: Exception) {
            lastSegment
        }
        // Remove control chars, path separators, and traversal sequences.
        val cleaned = decoded
            .replace(Regex("[\\u0000-\\u001f/\\\\]"), "_")
            .replace("..", "_")
            .trim { it == ' ' || it == '.' }
            .replace(Regex("[<>:\"|?*]"), "_")
        return if (cleaned.isBlank()) fallback else cleaned.take(180)
    }
}
