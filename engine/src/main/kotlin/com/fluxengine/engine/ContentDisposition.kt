package com.fluxengine.engine

/**
 * Content-Disposition filename extraction (spec §06).
 * Supports `filename="..."`, bare `filename=token`, and RFC 5987/6266
 * `filename*=UTF-8''percent-encoded` (which takes precedence per RFC).
 */
object ContentDisposition {

    fun fileName(header: String?): String? {
        if (header.isNullOrBlank()) return null

        // filename*=charset'lang'value  (value is percent-encoded)
        val extended = Regex(
            """filename\*\s*=\s*([^']*)'[^']*'([^;]*)""",
            RegexOption.IGNORE_CASE,
        ).find(header)
        if (extended != null) {
            val charset = extended.groupValues[1].trim().lowercase()
            val raw = extended.groupValues[2].trim().trim('"')
            // Manual percent-decoding: URLDecoder is form-encoding and would
            // corrupt literal '+' characters (RFC 5987 uses '+' literally).
            val decoded = percentDecode(
                raw,
                if (charset == "iso-8859-1") "ISO-8859-1" else "UTF-8",
            )
            val sanitized = UrlValidator.sanitizeFileName(decoded)
            if (sanitized.isNotBlank()) return sanitized
        }

        // filename="quoted" or filename=token
        val plain = Regex(
            """filename\s*=\s*(?:"([^"]*)"|([^;]+))""",
            RegexOption.IGNORE_CASE,
        ).find(header)
        if (plain != null) {
            val raw = plain.groupValues[1].ifBlank { plain.groupValues[2] }.trim()
            val sanitized = UrlValidator.sanitizeFileName(raw)
            if (sanitized.isNotBlank()) return sanitized
        }
        return null
    }

    /** Percent-decode per RFC 5987 without form-encoding '+' semantics. */
    private fun percentDecode(raw: String, charsetName: String): String {
        val out = java.io.ByteArrayOutputStream()
        val charset = java.nio.charset.Charset.forName(charsetName)
        var i = 0
        while (i < raw.length) {
            if (raw[i] == '%' && i + 2 < raw.length) {
                val hex = raw.substring(i + 1, i + 3)
                val value = hex.toIntOrNull(16)
                if (value != null && value in 0..255 && hex.length == 2) {
                    out.write(value)
                    i += 3
                    continue
                }
            }
            out.write(raw.substring(i, i + 1).toByteArray(charset))
            i++
        }
        return String(out.toByteArray(), charset)
    }
}
