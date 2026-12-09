package app.shilex.android.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZoneOffset

class ChatLogTest {
    private val utc: ZoneId = ZoneOffset.UTC
    private fun said(user: Boolean, text: String, at: Long = 0) = Said(user, text, at)

    @Test
    fun roundTripsAndSurvivesBadStorage() {
        val lines = listOf(said(true, "hello", 5), said(false, "hi dost", 6))
        assertEquals(lines, ChatLog.decode(ChatLog.encode(lines)))
        assertEquals(emptyList<Said>(), ChatLog.decode(null))
        assertEquals(emptyList<Said>(), ChatLog.decode("{oops"))
        assertEquals(1, ChatLog.decode("""[{"u":true,"t":"a"},{"u":false,"t":"  "},5]""").size)
    }

    @Test
    fun appendDropsBlanksCutsLongLinesAndCaps() {
        val long = "x".repeat(1000)
        val a = ChatLog.append(emptyList(), listOf(said(true, "  "), said(true, long), said(false, " ok ")))
        assertEquals(2, a.size)
        assertEquals(ChatLog.MAX_LINE, a[0].text.length)
        assertEquals("ok", a[1].text)
        var many = emptyList<Said>()
        for (i in 1..ChatLog.MAX_LINES + 100) many = ChatLog.append(many, listOf(said(true, "m$i")))
        assertEquals(ChatLog.MAX_LINES, many.size)
        assertEquals("m${ChatLog.MAX_LINES + 100}", many.last().text)
        assertEquals("m101", many.first().text)
    }

    @Test
    fun blockIsOldestFirstLabelledAndDated() {
        // 2 Dec 2026 12:30 UTC
        val at = java.time.LocalDateTime.of(2026, 12, 2, 12, 30).toInstant(ZoneOffset.UTC).toEpochMilli()
        val block = ChatLog.block(listOf(said(true, "mera naam Sonu hai", at), said(false, "Theek hai Sonu", at)), utc)
        assertEquals("[2 Dec, 12:30] User: mera naam Sonu hai\n[2 Dec, 12:30] You: Theek hai Sonu", block)
        assertEquals("User: no time", ChatLog.block(listOf(said(true, "no time")), utc))
        assertEquals("", ChatLog.block(emptyList(), utc))
    }

    @Test
    fun blockKeepsTheNewestThatFit() {
        val lines = (1..100).map { said(it % 2 == 0, "line $it " + "y".repeat(280)) }
        val block = ChatLog.block(lines, utc)
        assertTrue(block.length <= ChatLog.MAX_BLOCK)
        assertTrue(block.contains("line 100 "))
        assertTrue(!block.contains("line 1 "))
        assertTrue(block.indexOf("line 99 ") < block.indexOf("line 100 "))
    }
}
