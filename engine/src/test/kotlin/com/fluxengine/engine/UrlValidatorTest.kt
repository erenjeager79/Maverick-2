package com.fluxengine.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UrlValidatorTest {

    @Test
    fun `accepts http and https urls`() {
        assertTrue(UrlValidator.isValidDirectUrl("https://example.com/file.zip"))
        assertTrue(UrlValidator.isValidDirectUrl("http://example.com/a/b?x=1"))
        assertTrue(UrlValidator.isValidDirectUrl("  https://example.com  "))
    }

    @Test
    fun `rejects non-http schemes and malformed input`() {
        assertFalse(UrlValidator.isValidDirectUrl(""))
        assertFalse(UrlValidator.isValidDirectUrl("ftp://example.com/f"))
        assertFalse(UrlValidator.isValidDirectUrl("file:///etc/passwd"))
        assertFalse(UrlValidator.isValidDirectUrl("javascript:alert(1)"))
        assertFalse(UrlValidator.isValidDirectUrl("http://"))
        assertFalse(UrlValidator.isValidDirectUrl("http:// bad host.com/x"))
        assertFalse(UrlValidator.isValidDirectUrl("not a url"))
        assertFalse(UrlValidator.isValidDirectUrl("x".repeat(9000)))
    }

    @Test
    fun `filename extracted from url path`() {
        assertEquals(
            "file.zip",
            UrlValidator.fileNameFromUrl("https://example.com/dl/file.zip")
        )
        assertEquals(
            "archive.tar.gz",
            UrlValidator.fileNameFromUrl("https://example.com/dl/archive.tar.gz?a=1&b=2")
        )
    }

    @Test
    fun `filename percent decoding works`() {
        assertEquals(
            "my file.txt",
            UrlValidator.fileNameFromUrl("https://example.com/my%20file.txt")
        )
    }

    @Test
    fun `filename sanitization blocks traversal and illegal chars`() {
        val name = UrlValidator.fileNameFromUrl("https://example.com/..%2F..%2Fetc%2Fpasswd")
        assertFalse(name.contains("/"))
        assertFalse(name.contains("\\"))
        assertFalse(name.contains(".."))

        val weird = UrlValidator.fileNameFromUrl("https://example.com/a<b>c:d\"e|f?g*h")
        assertFalse(weird.contains("<"))
        assertFalse(weird.contains(">"))
        assertFalse(weird.contains("|"))
    }

    @Test
    fun `blank or root urls fall back to default name`() {
        assertEquals("download", UrlValidator.fileNameFromUrl("https://example.com/"))
        assertEquals("download", UrlValidator.fileNameFromUrl("https://example.com"))
        assertEquals("fallback.bin", UrlValidator.fileNameFromUrl("https://example.com/", "fallback.bin"))
    }

    @Test
    fun `long names are truncated`() {
        val longName = "a".repeat(500) + ".bin"
        val result = UrlValidator.fileNameFromUrl("https://example.com/$longName")
        assertTrue(result.length <= 180)
    }
}
