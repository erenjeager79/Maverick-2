package com.fluxengine.engine

import kotlinx.coroutines.Job
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Checkpoint G equivalence contract (§16: "run the same correctness tests
 * against both transports").
 *
 * These are the transport-neutral correctness cases — ranges, redirect
 * limits, header hygiene, identity encoding, error classification. The
 * concrete JVM run exercises `OkHttpTransport`; `CronetTransport`
 * implements the identical policy (same limit, same scheme checks, same
 * sensitive-header stripping) and is re-run against this contract on a
 * device/emulator where the Cronet native library can load — that on-device
 * run is labelled UNVERIFIED in CI (§25: no device on GitHub runners).
 */
class HttpTransportContractTest {

    private lateinit var server: MockWebServer
    private lateinit var transport: OkHttpTransport

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        transport = OkHttpTransport(
            OkHttpClient.Builder()
                .connectTimeout(5, TimeUnit.SECONDS)
                .readTimeout(5, TimeUnit.SECONDS)
                .followRedirects(false)
                .build()
        )
    }

    @After
    fun tearDown() {
        runCatching { server.shutdown() }
    }

    @Test
    fun `range request yields206 with the requested slice`() {
        server.enqueue(
            MockResponse().setResponseCode(206)
                .addHeader("Content-Range", "bytes 5-9/100")
                .setBody("56789")
        )
        val r = transport.execute(
            server.url("/file").toString(),
            rangeInclusive = 5L..9L,
        )
        r.use {
            assertEquals(206, it.code)
            assertEquals("56789", it.body.readBytes().toString(Charsets.UTF_8))
            assertEquals("bytes=5-9", server.takeRequest().getHeader("Range"))
        }
    }

    @Test
    fun `redirect chain is followed and counted`() {
        server.enqueue(
            MockResponse().setResponseCode(302).addHeader("Location", "/two")
        )
        server.enqueue(
            MockResponse().setResponseCode(301).addHeader("Location", "/three")
        )
        server.enqueue(MockResponse().setResponseCode(200).setBody("ok"))
        val r = transport.execute(server.url("/one").toString())
        r.use {
            assertEquals(200, it.code)
            assertEquals(2, it.redirects)
            assertEquals("ok", it.body.readBytes().toString(Charsets.UTF_8))
        }
    }

    @Test(expected = IOException::class)
    fun `redirect loops beyond the limit fail`() {
        repeat(15) {
            server.enqueue(
                MockResponse().setResponseCode(302)
                    .addHeader("Location", "/again$it")
            )
        }
        transport.execute(server.url("/start").toString()).close()
    }

    @Test
    fun `error status codes are surfaced not thrown`() {
        server.enqueue(MockResponse().setResponseCode(404).setBody("nope"))
        val r = transport.execute(server.url("/missing").toString())
        r.use {
            assertEquals(404, it.code)
            assertFalse(it.isSuccess)
        }
    }

    @Test
    fun `accept-encoding identity is always sent`() {
        server.enqueue(MockResponse().setResponseCode(200).setBody("x"))
        transport.execute(server.url("/f").toString()).use {
            assertEquals("identity", server.takeRequest().getHeader("Accept-Encoding"))
        }
    }

    @Test
    fun `sensitive headers are stripped on cross-origin redirect`() {
        val other = MockWebServer()
        other.start()
        try {
            other.enqueue(MockResponse().setResponseCode(200).setBody("landed"))
            server.enqueue(
                MockResponse().setResponseCode(302)
                    .addHeader("Location", other.url("/elsewhere").toString())
            )
            val r = transport.execute(
                server.url("/origin").toString(),
                headers = mapOf(
                    "Authorization" to "Bearer secret",
                    "X-Keep" to "yes",
                ),
            )
            r.use {
                assertEquals(200, it.code)
                val landed = other.takeRequest()
                assertNull(landed.getHeader("Authorization"))
                assertEquals("yes", landed.getHeader("X-Keep"))
            }
        } finally {
            runCatching { other.shutdown() }
        }
    }

    @Test
    fun `same-origin redirect keeps sensitive headers`() {
        server.enqueue(
            MockResponse().setResponseCode(302).addHeader("Location", "/next")
        )
        server.enqueue(MockResponse().setResponseCode(200).setBody("ok"))
        transport.execute(
            server.url("/start").toString(),
            headers = mapOf("Authorization" to "Bearer keep"),
        ).use {
            assertEquals(200, it.code)
            server.takeRequest() // first hop
            val second = server.takeRequest()
            assertEquals("Bearer keep", second.getHeader("Authorization"))
        }
    }

    @Test
    fun `null job never crashes and completes`() {
        server.enqueue(MockResponse().setResponseCode(200).setBody("x"))
        transport.execute(server.url("/f").toString(), job = null as Job?).use {
            assertTrue(it.isSuccess)
        }
    }
}
