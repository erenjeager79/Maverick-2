package com.fluxengine.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Content-Disposition parsing (spec §06). */
class ContentDispositionTest {

    @Test
    fun `quoted filename`() {
        assertEquals(
            "report.pdf",
            ContentDisposition.fileName("""attachment; filename="report.pdf"""")
        )
    }

    @Test
    fun `bare token filename`() {
        assertEquals(
            "data.bin",
            ContentDisposition.fileName("attachment; filename=data.bin")
        )
    }

    @Test
    fun `rfc5987 extended filename takes precedence`() {
        assertEquals(
            "€ rates.csv",
            ContentDisposition.fileName(
                "attachment; filename=\"fallback.csv\"; filename*=UTF-8''%E2%82%AC%20rates.csv"
            )
        )
    }

    @Test
    fun `filename with semicolon inside quotes`() {
        assertEquals(
            "weird;name.txt",
            ContentDisposition.fileName("""attachment; filename="weird;name.txt"""")
        )
    }

    @Test
    fun `missing or blank header returns null`() {
        assertNull(ContentDisposition.fileName(null))
        assertNull(ContentDisposition.fileName(""))
        assertNull(ContentDisposition.fileName("inline"))
    }

    @Test
    fun `traversal in filename is sanitized`() {
        val name = ContentDisposition.fileName(
            """attachment; filename="../../etc/passwd""""
        )
        assertNotNull(name)
        assertFalse(name!!.contains("/"))
        assertFalse(name.contains(".."))
    }

    private fun assertNotNull(name: String?) = assertTrue(name != null)
}

/** Filename conflict resolution (spec §06). */
class DestinationResolverTest {

    @Test
    fun `no conflict returns original`() {
        val dir = createTempDir()
        val f = DestinationResolver.resolve(dir, "file.zip")
        assertEquals("file.zip", f.name)
    }

    @Test
    fun `existing file gets numbered suffix`() {
        val dir = createTempDir()
        File(dir, "file.zip").writeText("x")
        assertEquals("file (1).zip", DestinationResolver.resolve(dir, "file.zip").name)
    }

    @Test
    fun `multiple conflicts increment`() {
        val dir = createTempDir()
        File(dir, "file.zip").writeText("x")
        File(dir, "file (1).zip").writeText("x")
        File(dir, "file (2).zip").writeText("x")
        assertEquals("file (3).zip", DestinationResolver.resolve(dir, "file.zip").name)
    }

    @Test
    fun `extensionless names still resolve`() {
        val dir = createTempDir()
        File(dir, "LICENSE").writeText("x")
        assertEquals("LICENSE (1)", DestinationResolver.resolve(dir, "LICENSE").name)
    }

    @Test
    fun `blank desired name falls back`() {
        val dir = createTempDir()
        assertEquals("download", DestinationResolver.resolve(dir, "   ").name)
    }

    private fun createTempDir(): File =
        java.nio.file.Files.createTempDirectory("flux-dst").toFile().also { it.deleteOnExit() }
}
