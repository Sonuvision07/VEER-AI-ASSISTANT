package app.shilex.android.web

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PageTextTest {
    @Test
    fun acceptsPublicLinksAndAddsHttps() {
        assertEquals("https://example.com/a?b=1", PageText.safeUrl(" https://example.com/a?b=1 "))
        assertEquals("https://news.site.in/x", PageText.safeUrl("news.site.in/x"))
        assertEquals("http://8.8.8.8/", PageText.safeUrl("http://8.8.8.8/"))
    }

    @Test
    fun refusesLocalPrivateAndOddLinks() {
        listOf(
            "http://localhost/x", "http://127.0.0.1/", "http://10.0.0.5/", "http://192.168.1.1/", "http://172.20.1.1/",
            "http://169.254.169.254/latest", "http://0.0.0.0/", "http://printer.local/", "http://intranet/", "file:///etc/passwd",
            "ftp://example.com/", "https://user:pw@example.com/", "http://999.1.1.1/", "javascript:alert(1)", "",
        ).forEach { assertNull(it, PageText.safeUrl(it)) }
        assertEquals("http://172.32.0.1/", PageText.safeUrl("http://172.32.0.1/"))
    }

    @Test
    fun extractsReadableText() {
        val html = """<html><head><title>T</title><style>p{}</style></head><body><script>var x=1;</script>
            <h1>Big &amp; news</h1><p>First   line<br>second</p><!-- hidden --><div>a</div><ul><li>one</li></ul></body></html>"""
        val text = PageText.extract(html)
        assertTrue(text.contains("Big & news"))
        assertTrue(text.contains("First line"))
        assertTrue(text.contains("second"))
        assertTrue(text.contains("one"))
        assertFalse(text.contains("var x"))
        assertFalse(text.contains("hidden"))
        assertFalse(text.contains("<"))
    }

    @Test
    fun capsLength() {
        assertEquals(PageText.MAX_CHARS, PageText.extract("<p>" + "word ".repeat(5000) + "</p>").length)
    }
}
