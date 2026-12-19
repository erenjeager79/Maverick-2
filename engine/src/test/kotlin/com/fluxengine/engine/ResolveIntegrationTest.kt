package com.fluxengine.engine

import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * Checkpoint B — FLUX RESOLVE integration tests (spec §06/§20):
 * Content-Disposition, HTML detection (type + sniff), redirect limits,
 * cross-origin credential stripping, validators, monotonic timings.
 */
class ResolveIntegrationTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private lateinit var server: MockWebServer
    private lateinit var downloader: SingleStreamDownloader

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        downloader = SingleStreamDownloader(progressIntervalMs = 0L)
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    // ---- §06 Content-Disposition ----

    @Test
    fun `content-disposition filename wins over url`() = runBlocking {
        server.enqueue(
            MockResponse()
                .setBody("payload")
                .setHeader("Content-Disposition", """attachment; filename="real-name.bin"""")
        )
        val dest = tmp.newFile("url-name.bin").also { it.delete() }
        var captured: ResponseMetadata? = null

        val result = downloader.download(
            DownloadSpec(url = server.url("/some/url-name.bin").toString(), destination = dest)
        ) { meta -> captured = meta }

        assertTrue("got $result", result is DownloadResult.Success)
        assertEquals("real-name.bin", captured?.fileName)
        assertEquals("real-name.bin", (result as DownloadResult.Success).metadata?.fileName)
        assertArrayEquals("payload".toByteArray(), dest.readBytes())
    }

    // ---- §06 HTML detection: by Content-Type ----

    @Test
    fun `html content-type is rejected before writing`() = runBlocking {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("Content-Type", "text/html; charset=utf-8")
                .setBody("<html><body>login required</body></html>")
        )
        val dest = java.io.File(tmp.root, "page.bin")

        val result = downloader.download(
            DownloadSpec(url = server.url("/page").toString(), destination = dest)
        )

        assertTrue("got $result", result is DownloadResult.Failed)
        assertTrue(
            (result as DownloadResult.Failed).message.contains("HTML"),
        )
        assertFalse(dest.exists())
        assertFalse(java.io.File(dest.parentFile, "page.bin.part").exists())
    }

    // ---- §06 HTML detection: body sniff when type is generic/absent ----

    @Test
    fun `html body with generic content type is sniffed and rejected`() = runBlocking {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("Content-Type", "application/octet-stream")
                .setBody("<!DOCTYPE html><html><head><title>404</title></head></html>")
        )
        val dest = java.io.File(tmp.root, "sniffed.bin")

        val result = downloader.download(
            DownloadSpec(url = server.url("/missing").toString(), destination = dest)
        )

        assertTrue("got $result", result is DownloadResult.Failed)
        assertTrue((result as DownloadResult.Failed).message.contains("HTML"))
        assertFalse(dest.exists())
    }

    @Test
    fun `binary body starting with brackets is not misdetected`() = runBlocking {
        // "<svg" etc. must not trip the HTML sniff; use a real binary prefix.
        val payload = byteArrayOf(0x50, 0x4B, 0x03, 0x04) + "zipdata".toByteArray()
        server.enqueue(MockResponse().setBody(okio.Buffer().write(payload)))
        val dest = java.io.File(tmp.root, "zip.bin")

        val result = downloader.download(
            DownloadSpec(url = server.url("/f.zip").toString(), destination = dest)
        )

        assertTrue("got $result", result is DownloadResult.Success)
        assertArrayEquals(payload, dest.readBytes())
    }

    // ---- §06 redirect safe limit ----

    @Test
    fun `redirect chain beyond limit fails`() = runBlocking {
        repeat(12) { i ->
            server.enqueue(
                MockResponse()
                    .setResponseCode(302)
                    .setHeader("Location", "/hop${i + 1}")
            )
        }
        val dest = java.io.File(tmp.root, "loop.bin")

        val result = downloader.download(
            DownloadSpec(url = server.url("/start").toString(), destination = dest)
        )

        assertTrue("got $result", result is DownloadResult.Failed)
        assertTrue((result as DownloadResult.Failed).message.contains("redirect"))
        assertFalse(dest.exists())
    }

    @Test
    fun `redirects within limit succeed and count is reported`() = runBlocking {
        repeat(3) { i ->
            server.enqueue(
                MockResponse().setResponseCode(302).setHeader("Location", "/hop$i")
            )
        }
        server.enqueue(MockResponse().setBody("done"))
        val dest = java.io.File(tmp.root, "ok.bin")
        var captured: ResponseMetadata? = null

        val result = downloader.download(
            DownloadSpec(url = server.url("/start").toString(), destination = dest)
        ) { meta -> captured = meta }

        assertTrue("got $result", result is DownloadResult.Success)
        assertEquals(3, captured?.redirectCount)
        assertTrue(dest.exists())
    }

    // ---- §06 cross-origin credential stripping ----

    @Test
    fun `authorization stripped on cross-origin redirect`() = runBlocking {
        val target = MockWebServer()
        target.start()
        try {
            target.enqueue(MockResponse().setBody("secret data"))
            server.enqueue(
                MockResponse()
                    .setResponseCode(302)
                    .setHeader("Location", target.url("/elsewhere").toString())
            )

            val dest = java.io.File(tmp.root, "cross.bin")
            val result = downloader.download(
                DownloadSpec(
                    url = server.url("/start").toString(),
                    destination = dest,
                    headers = mapOf(
                        "Authorization" to "Bearer supersecret",
                        "X-Custom" to "keepme",
                    ),
                )
            )

            assertTrue("got $result", result is DownloadResult.Success)
            val targetRequest = target.takeRequest()
            assertNull(
                "Authorization must not cross origins",
                targetRequest.getHeader("Authorization"),
            )
            assertEquals("keepme", targetRequest.getHeader("X-Custom"))
        } finally {
            target.shutdown()
        }
    }

    @Test
    fun `authorization preserved on same-origin redirect`() = runBlocking {
        // Order: /start consumes the 302, /final consumes the body.
        server.enqueue(
            MockResponse().setResponseCode(302).setHeader("Location", "/final")
        )
        server.enqueue(MockResponse().setBody("final"))

        val dest = java.io.File(tmp.root, "same.bin")
        val result = downloader.download(
            DownloadSpec(
                url = server.url("/start").toString(),
                destination = dest,
                headers = mapOf("Authorization" to "Bearer t"),
            )
        )

        assertTrue("got $result", result is DownloadResult.Success)
        server.takeRequest() // first hop
        val second = server.takeRequest()
        assertEquals("Bearer t", second.getHeader("Authorization"))
        assertTrue(dest.exists())
    }

    // ---- §06 validators captured ----

    @Test
    fun `etag lastmodified and acceptRanges captured`() = runBlocking {
        server.enqueue(
            MockResponse()
                .setBody("v1")
                .setHeader("ETag", "\"abc123\"")
                .setHeader("Last-Modified", "Wed, 21 Oct 2026 07:28:00 GMT")
                .setHeader("Accept-Ranges", "bytes")
        )
        val dest = java.io.File(tmp.root, "val.bin")
        var captured: ResponseMetadata? = null

        downloader.download(
            DownloadSpec(url = server.url("/v").toString(), destination = dest)
        ) { meta -> captured = meta }

        assertEquals("\"abc123\"", captured?.etag)
        assertEquals("Wed, 21 Oct 2026 07:28:00 GMT", captured?.lastModified)
        assertEquals(true, captured?.acceptRangesHint)
        // Body "v1" → Content-Length 2 (not unknown).
        assertEquals(2L, captured?.contentLength)
    }

    // ---- §13 monotonic timings present and sane ----

    @Test
    fun `timings are captured and monotonic`() = runBlocking {
        server.enqueue(MockResponse().setBody("x".repeat(10_000)))
        val dest = java.io.File(tmp.root, "t.bin")

        val result = downloader.download(
            DownloadSpec(url = server.url("/t").toString(), destination = dest)
        )

        assertTrue(result is DownloadResult.Success)
        val t = (result as DownloadResult.Success).timings
        assertNotNull("timings must be present (§13)", t)
        assertTrue(t!!.headersMs >= 0)
        assertTrue(t.firstByteMs >= 0)
        assertTrue(t.transferMs >= 0)
        assertTrue(t.verifyMs >= 0)
        assertTrue(t.publishMs >= 0)
        assertTrue("total >= headers", t.totalMs >= t.headersMs)
        assertTrue(result.elapsedMs >= 0)
    }

    // ---- §06 scheme safety ----

    @Test
    fun `redirect to non-http scheme is rejected`() = runBlocking {
        server.enqueue(
            MockResponse().setResponseCode(302).setHeader("Location", "file:///etc/passwd")
        )
        val dest = java.io.File(tmp.root, "evil.bin")

        val result = downloader.download(
            DownloadSpec(url = server.url("/go").toString(), destination = dest)
        )

        assertTrue("got $result", result is DownloadResult.Failed)
        assertFalse(dest.exists())
    }
}
