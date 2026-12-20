package com.fluxengine.engine

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.security.MessageDigest

/**
 * §10 buffer benchmark: 16 / 32 / 64 / 128 / 256 / 512 KB candidates over
 * the real hot path (chunk copy + SHA-256 update — what every transfer does
 * per buffer fill). Median of repeated runs; results are written to
 * `buffer-bench.log` (picked up by the CI report) and the chosen default
 * must stay within a robust margin of the measured best so the published
 * configuration is backed by numbers, not guesses.
 *
 * CI runners are noisy: the assertion uses a generous 60% margin on the
 * median; the table itself is the record.
 */
class BufferBenchmarkTest {

    @Test
    fun `benchmark 16-512KB buffers and keep the default competitive`() {
        val candidatesKb = listOf(16, 32, 64, 128, 256, 512)
        val chunkSource = ByteArray(8 * 1024 * 1024) { (it % 251).toByte() }
        val bytesPerRun = 64L * 1024 * 1024 // 64 MiB per sample
        val samples = 5

        val rates = LinkedHashMap<Int, Double>() // size -> MiB/s (median)
        for (kb in candidatesKb) {
            val size = kb * 1024
            val perSample = mutableListOf<Double>()
            repeat(samples) {
                val digest = MessageDigest.getInstance("SHA-256")
                val buf = ByteArray(size)
                var processed = 0L
                val t0 = System.nanoTime()
                while (processed < bytesPerRun) {
                    val n = minOf(buf.size.toLong(), bytesPerRun - processed).toInt()
                    val srcOff = (processed % chunkSource.size).toInt()
                    val copy = minOf(n, chunkSource.size - srcOff)
                    System.arraycopy(chunkSource, srcOff, buf, 0, copy)
                    if (copy < n) System.arraycopy(chunkSource, 0, buf, copy, n - copy)
                    digest.update(buf, 0, n)
                    processed += n
                }
                val seconds = (System.nanoTime() - t0) / 1e9
                perSample.add((processed / (1024 * 1024)) / seconds)
            }
            val sorted = perSample.sorted()
            rates[kb] = sorted[sorted.size / 2]
        }

        val chosenKb = SingleStreamDownloader.BUFFER_SIZE / 1024
        val chosen = rates.getValue(chosenKb)
        val bestKb = rates.maxBy { it.value }.key
        val best = rates.getValue(bestKb)

        val table = buildString {
            appendLine("# §10 buffer benchmark (median of $samples × 64 MiB)")
            appendLine("# path: chunk copy + SHA-256 update (per buffer fill)")
            appendLine("# runner: GitHub Actions (noisy — indicative)")
            appendLine("size_kB\tMiB_per_s")
            for ((kb, r) in rates) {
                appendLine("$kb\t%.1f".format(r))
            }
            appendLine("chosen=${chosenKb}kB (%.1f MiB/s)".format(chosen))
            appendLine("best=${bestKb}kB (%.1f MiB/s)".format(best))
        }
        // Best-effort record for the CI report; never fails the test.
        runCatching { File("buffer-bench.log").writeText(table) }
        println(table)

        assertTrue(
            "chosen ${chosenKb}KB (${ "%.1f".format(chosen)} MiB/s) must stay " +
                "within 60% of the measured best ${bestKb}KB " +
                "(${ "%.1f".format(best)} MiB/s)\n$table",
            chosen >= best * 0.60,
        )
    }
}
