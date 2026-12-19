package com.fluxengine.engine

import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.security.MessageDigest

/**
 * Checkpoint A integrity + HTTP behavior tests (spec §20 HTTP TESTS subset:
 * valid download, zero-byte, unknown length, truncated, HTTP error codes).
 * Every successful download must match expected contents and known checksum
 * (§20: "Every successful controlled download must match its expected
 * contents and known checksum").
 */
class SingleStreamDownloaderTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private lateinit var server: MockWebServer
    private lateinit var downloader: SingleStreamDownloader

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        // Short progress interval so tests see at least one throttled emission.
        downloader = SingleStreamDownloader(progressIntervalMs = 0L)
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it) }

    // ---- §20: valid download with known checksum ----

    @Test
    fun `valid download verifies sha256 and publishes file`() = runBlocking {
        val payload = ByteArray(200_000) { (it % 251).toByte() } // > 3 buffers
        server.enqueue(MockResponse().setBody(okio.Buffer().write(payload)))

        val dest = tmp.newFile("payload.bin")
        dest.delete() // downloader creates it via .part + rename

        val result = downloader.download(
            DownloadSpec(url = server.url("/file.bin").toString(), destination = dest)
        )

        assertTrue("expected Success, got $result", result is DownloadResult.Success)
        result as DownloadResult.Success
        assertEquals(payload.size.toLong(), result.bytesDownloaded)
        assertEquals(sha256Hex(payload), result.sha256)
        assertArrayEquals(payload, dest.readBytes())
        assertFalse("part file must be gone", 
            java.io.File(dest.parentFile, "payload.bin.part").exists())
    }

    @Test
    fun `expected sha mismatch fails and does not publish`() = runBlocking {
        val payload = "hello flux".toByteArray()
        server.enqueue(MockResponse().setBody(String(payload)))

        val dest = java.io.File(tmp.root, "mismatch.bin")
        val result = downloader.download(
            DownloadSpec(
                url = server.url("/m.bin").toString(),
                destination = dest,
                expectedSha256 = "0".repeat(64),
            )
        )

        assertTrue(result is DownloadResult.Failed)
        assertFalse("destination must not exist", dest.exists())
        assertFalse(
            java.io.File(dest.parentFile, "mismatch.bin.part").exists()
        )
    }

    // ---- §20: zero-byte file ----

    @Test
    fun `zero byte file completes with empty sha`() = runBlocking {
        server.enqueue(MockResponse().setBody(""))

        val dest = java.io.File(tmp.root, "empty.bin")
        val result = downloader.download(
            DownloadSpec(url = server.url("/e.bin").toString(), destination = dest)
        )

        assertTrue("got $result", result is DownloadResult.Success)
        result as DownloadResult.Success
        assertEquals(0L, result.bytesDownloaded)
        assertEquals(0L, dest.length())
        // SHA-256 of empty input
        assertEquals(
            "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
            result.sha256
        )
    }

    // ---- §20: unknown length (chunked) ----

    @Test
    fun `chunked response with unknown length completes`() = runBlocking {
        val payload = ByteArray(50_000) { it.toByte() }
        server.enqueue(
            MockResponse()
                .setChunkedBody(okio.Buffer().write(payload), 4096)
        )

        val dest = java.io.File(tmp.root, "chunked.bin")
        val progress = mutableListOf<DownloadProgress>()
        val result = downloader.download(
            DownloadSpec(url = server.url("/c.bin").toString(), destination = dest),
            onProgress = { progress.add(it) },
        )

        assertTrue("got $result", result is DownloadResult.Success)
        result as DownloadResult.Success
        assertEquals(payload.size.toLong(), result.bytesDownloaded)
        assertEquals(-1L, result.totalBytes) // unknown must stay -1, never 0 (§10)
        assertArrayEquals(payload, dest.readBytes())
        assertTrue("progress must be reported", progress.isNotEmpty())
        assertEquals(-1L, progress.first().totalBytes)
    }

    // ---- §20: HTTP error codes ----

    @Test
    fun `http 404 is classified as failed with code`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(404).setBody("nope"))
        val dest = java.io.File(tmp.root, "404.bin")

        val result = downloader.download(
            DownloadSpec(url = server.url("/missing.bin").toString(), destination = dest)
        )

        assertTrue(result is DownloadResult.Failed)
        result as DownloadResult.Failed
        assertEquals(404, result.httpCode)
        assertFalse(dest.exists())
    }

    @Test
    fun `http 500 is classified as failed with code`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(500).setBody("boom"))
        val dest = java.io.File(tmp.root, "500.bin")

        val result = downloader.download(
            DownloadSpec(url = server.url("/err.bin").toString(), destination = dest)
        )

        assertTrue(result is DownloadResult.Failed)
        assertEquals(500, (result as DownloadResult.Failed).httpCode)
    }

    // ---- §20: truncated response (declared length > actual) ----

    @Test
    fun `truncated response fails and leaves no published file`() = runBlocking {
        // Fixed-length body shorter than declared Content-Length: MockWebServer
        // disconnects early when the body buffer is exhausted after a larger
        // Content-Length header override.
        server.enqueue(
            MockResponse()
                .setBody("short")
                .setHeader("Content-Length", "1000")
                .setSocketPolicy(okhttp3.mockwebserver.SocketPolicy.DISCONNECT_AT_END)
        )
        val dest = java.io.File(tmp.root, "trunc.bin")

        // MockWebServer's early disconnect surfaces as IOException from the
        // transport; either classification path must NOT publish (§10).
        val result = try {
            downloader.download(
                DownloadSpec(url = server.url("/t.bin").toString(), destination = dest)
            )
        } catch (e: java.io.IOException) {
            DownloadResult.Failed(null, e.message ?: "I/O error")
        }

        assertFalse("must not publish truncated file", dest.exists())
        assertFalse(
            "part file must not survive as published data",
            java.io.File(dest.parentFile, "trunc.bin.part").exists() && dest.exists()
        )
        assertTrue("expected Failed, got $result", result is DownloadResult.Failed)
    }

    // ---- redirect chain (§20) ----

    @Test
    fun `redirect chain is followed to final content`() = runBlocking {
        server.enqueue(
            MockResponse()
                .setResponseCode(302)
                .setHeader("Location", "/final.bin")
        )
        val payload = "redirected payload".toByteArray()
        server.enqueue(MockResponse().setBody(String(payload)))

        val dest = java.io.File(tmp.root, "redir.bin")
        val result = downloader.download(
            DownloadSpec(url = server.url("/start.bin").toString(), destination = dest)
        )

        assertTrue("got $result", result is DownloadResult.Success)
        assertArrayEquals(payload, dest.readBytes())
    }

    // ---- cancellation leaves no published file (§05/§20 cancel during writes) ----

    @Test
    fun `cancellation during transfer does not publish`() = runBlocking {
        val payload = ByteArray(1_000_000) { it.toByte() }
        server.enqueue(
            MockResponse()
                .setBody(okio.Buffer().write(payload))
                .throttleBody(16 * 1024, 50, java.util.concurrent.TimeUnit.MILLISECONDS)
        )
        val dest = java.io.File(tmp.root, "cancel.bin")

        val job = launch {
            downloader.download(
                DownloadSpec(url = server.url("/slow.bin").toString(), destination = dest)
            )
        }
        // Let the transfer start, then cancel mid-stream.
        delay(200)
        job.cancelAndJoin()

        assertFalse("cancelled download must not publish", dest.exists())
    }

    // ---- connection failure classification ----

    @Test
    fun `connection refused yields failed result via downloadCatching`() = runBlocking {
        server.shutdown() // ensure nothing listens
        val dest = java.io.File(tmp.root, "refused.bin")

        val result = downloader.downloadCatching(
            DownloadSpec(url = server.url("/gone.bin").toString(), destination = dest)
        )

        assertTrue("got $result", result is DownloadResult.Failed)
        assertFalse(dest.exists())
    }

    // ---- request hygiene (§06/§08 identity encoding) ----

    @Test
    fun `request uses identity encoding and get method`() = runBlocking {
        server.enqueue(MockResponse().setBody("x"))
        val dest = java.io.File(tmp.root, "hdr.bin")

        downloader.download(
            DownloadSpec(url = server.url("/h.bin").toString(), destination = dest)
        )

        val recorded = server.takeRequest()
        assertEquals("GET", recorded.method)
        assertEquals("identity", recorded.getHeader("Accept-Encoding"))
        assertNotNull(recorded.getHeader("User-Agent"))
    }
}
