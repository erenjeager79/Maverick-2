package com.fluxengine.engine

import java.io.File

/**
 * Filename conflict resolution (spec §06): if `desired` exists in [dir],
 * returns `base (1).ext`, `base (2).ext`, … — first free slot.
 * Pure function of current directory state; call before starting a download.
 */
object DestinationResolver {

    fun resolve(dir: File, desired: String): File {
        val name = UrlValidator.sanitizeFileName(desired).ifBlank { "download" }
        val first = File(dir, name)
        if (!first.exists()) return first

        val dot = name.lastIndexOf('.')
        // Leading dot files (".hidden") have no extension part to split on.
        val base = if (dot > 0) name.substring(0, dot) else name
        val ext = if (dot > 0) name.substring(dot) else ""

        var i = 1
        while (i < 10_000) {
            val candidate = File(dir, "$base ($i)$ext")
            if (!candidate.exists()) return candidate
            i++
        }
        // Pathological: give up deterministically rather than loop forever.
        return File(dir, "$base (${System.nanoTime()})$ext")
    }
}
