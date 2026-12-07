package app.shilex.android.tools

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId

class PhotoRulesTest {
    private val utc = ZoneId.of("UTC")

    @Test fun datesCoverWholeDays() {
        assertEquals(1_700_000_000_000L - 1_700_000_000_000L % 86_400_000L, PhotoRules.dayStart("2023-11-14", utc))
        assertEquals(PhotoRules.dayStart("2023-11-15", utc), PhotoRules.dayEnd("2023-11-14", utc))
        assertNull(PhotoRules.dayStart("kal", utc))
        assertNull(PhotoRules.dayEnd("2023-13-45", utc))
    }

    @Test fun likeTakesSymbolsLiterally() {
        assertEquals("%goa%", PhotoRules.like(" goa "))
        assertEquals("%100\\% a\\_b%", PhotoRules.like("100% a_b"))
    }

    @Test fun selectionMatchesItsArguments() {
        val (none, noArgs) = PhotoRules.selection(null, null, "", "")
        assertNull(none)
        assertEquals(0, noArgs.size)
        val (sql, args) = PhotoRules.selection(1000L, 2000L, "Camera", "IMG")
        assertEquals(sql!!.count { it == '?' }, args.size)
        assertEquals(listOf("1000", "1", "2000", "2", "%Camera%", "%IMG%"), args.toList())
    }

    @Test fun answersAndLines() {
        assertTrue(PhotoRules.isYes(" yes."))
        assertFalse(PhotoRules.isYes("No"))
        assertFalse(PhotoRules.isYes(null))
        assertEquals("1) a.jpg, 1970-01-02, album Camera", PhotoRules.line(1, "a.jpg", 86_400_000L, "Camera", utc))
        assertEquals("2) b.jpg, date unknown", PhotoRules.line(2, "b.jpg", 0, "", utc))
    }
}
