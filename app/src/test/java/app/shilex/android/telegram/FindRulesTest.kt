package app.shilex.android.telegram

import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class FindRulesTest {
    private val now = 10_000L

    private fun msg(chat: Long, type: String, text: String, date: Long = now - 5, bot: Boolean = false) =
        """{"update_id":1,"message":{"chat":{"id":$chat,"type":"$type"},"from":{"is_bot":$bot},"date":$date,"text":"$text"}}"""

    private fun cmds(owner: Long?, code: String?, vararg items: String) =
        FindRules.commands(JSONArray("[" + items.joinToString(",") + "]"), owner, code, now)

    @Test fun pairsOnlyWithTheRightCode() {
        assertEquals(listOf(FindCommand(FindKind.Pair, 5)), cmds(null, "123456", msg(5, "private", "/pair 123456")))
        assertTrue(cmds(null, "123456", msg(5, "private", "/pair 000000")).isEmpty())
        assertTrue(cmds(null, null, msg(5, "private", "/pair 123456")).isEmpty())
    }

    @Test fun ringAndStopOnlyFromTheOwner() {
        assertEquals(listOf(FindCommand(FindKind.Ring, 5)), cmds(5, null, msg(5, "private", "/ring")))
        assertEquals(listOf(FindCommand(FindKind.Stop, 5)), cmds(5, null, msg(5, "private", "/stopring@MyBot")))
        assertTrue(cmds(5, null, msg(6, "private", "/ring")).isEmpty())
        assertTrue(cmds(null, null, msg(5, "private", "/ring")).isEmpty())
    }

    @Test fun groupsBotsAndOldMessagesAreIgnored() {
        assertTrue(cmds(5, null, msg(5, "group", "/ring")).isEmpty())
        assertTrue(cmds(5, null, msg(5, "private", "/ring", bot = true)).isEmpty())
        assertTrue(cmds(5, null, msg(5, "private", "/ring", date = now - FindRules.MAX_AGE_SECONDS - 1)).isEmpty())
    }

    @Test fun codeIsSixDigits() {
        repeat(50) { assertTrue(Regex("^[1-9]\\d{5}$").matches(FindRules.newCode(Random(it)))) }
    }
}
