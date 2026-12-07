package app.shilex.android.docs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DocRulesTest {
    @Test fun formatsDefaultToPdf() {
        assertEquals("md", DocRules.format(".MD"))
        assertEquals("pdf", DocRules.format("docx"))
        assertEquals("text/plain", DocRules.mime("txt"))
    }

    @Test fun fileNamesAreSafe() {
        assertEquals("Leave application.pdf", DocRules.fileName("Leave/application?", "pdf"))
        assertEquals("Document.txt", DocRules.fileName("///", "txt"))
        assertTrue(DocRules.fileName("a".repeat(200), "md").length <= 53)
    }

    @Test fun wrapsAndPaginates() {
        val lines = DocRules.wrap("one two three four five", 9)
        assertEquals(listOf("one two", "three", "four five"), lines)
        assertEquals(listOf("", "a"), DocRules.wrap("\na", 9))
        assertEquals(listOf("abcd", "efgh"), DocRules.wrap("abcdefgh", 4))
        assertEquals(3, DocRules.pages(List(100) { "x" }).size)
        assertEquals(1, DocRules.pages(emptyList()).size)
    }
}
