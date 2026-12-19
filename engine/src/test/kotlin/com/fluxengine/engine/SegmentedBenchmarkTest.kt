package com.fluxengine.engine

import okhttp3.mockwebserver.MockWebServer
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.security.MessageDigest
import kotlin.random.Random
import kotlin.system.measureTimeMillis

/**
 * Checkpoint C benchmark (spec §12 BENCHMARKS: useful bytes / elapsed time):
 * fixed 4 MiB payload, throttled server (256 KiB / 100 ms per response),
 * same bytes via single stream vs 4-worker segmented transfer.
 *
 * Results are appended to `engine/build/benchmark-results.txt`, which
 * `collect_report.py` folds into `docs/CI_REPORT.md`.
 */
class SegmentedBenchmarkTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun payload(size: Int): ByteArray {
        val rnd = Random(99)
        return ByteArray(size) { rnd.nextInt(256).toByte() }
    }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it) }

    @Test
    fun `segmented transfer beats single stream on throttled server`() = runBlocking {
        val data = payload(4 * 1024 * 1024) // 4 MiB fixed
        val throttleBytes = 256L * 1024
        val throttlePeriodMs = 100L

        // ---- Serial baseline (workers=1 → single stream, no probe) ----
        server.dispatcher = RangeDispatcher(
            data, throttleBytes = throttleBytes, throttlePeriodMs = throttlePeriodMs,
        )
        val serialFile = File(tmp.root, "serial.bin")
        val serialMs = measureTimeMillis {
            val r = SegmentedDownloader(workers = 1).download(
                DownloadSpec(url = server.url("/f.bin").toString(), destination = serialFile),
            )
            assertTrue("serial failed: $r", r is DownloadResult.Success)
        }
        assertArrayEquals(data, serialFile.readBytes())

        // ---- Parallel (probe + 4 workers) ----
        server.dispatcher = RangeDispatcher(
            data, throttleBytes = throttleBytes, throttlePeriodMs = throttlePeriodMs,
        )
        val parFile = File(tmp.root, "parallel.bin")
        val parMs = measureTimeMillis {
            val r = SegmentedDownloader(workers = 4).download(
                DownloadSpec(url = server.url("/f.bin").toString(), destination = parFile),
            )
            assertTrue("parallel failed: $r", r is DownloadResult.Success)
        }
        assertArrayEquals(data, parFile.readBytes())
        assertEquals(sha256(data), sha256(parFile.readBytes()))

        val speedup = serialMs.toDouble() / parMs.toDouble()
        val line = buildString {
            appendLine("== Checkpoint C: segmented vs single-stream (throttled) ==")
            appendLine("payloadBytes=${data.size} throttle=${throttleBytes}B/${throttlePeriodMs}ms")
            appendLine("serialMs=$serialMs workers=1")
            appendLine("parallelMs=$parMs workers=4 probeWindow=${SegmentedDownloader.PROBE_WINDOW_BYTES}")
            appendLine("speedup=%.2fx".format(speedup))
        }
        // Machine-readable results for CI report collection (§12).
        File("build/benchmark-results.txt").apply {
            parentFile?.mkdirs()
            writeText(line)
        }
        println(line)

        // Loose safety margin: parallel must not be slower than serial (§20).
        assertTrue(
            "parallel ($parMs ms) should beat serial ($serialMs ms)",
            parMs <= serialMs,
        )
    }
}
