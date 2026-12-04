package app.shilex.android.telegram

import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TelegramRulesTest {
    private val updates = JSONArray(
        """[
          {"update_id":10,"message":{"message_id":1,"chat":{"id":-100,"type":"supergroup","title":"Source"},"from":{"is_bot":false},"text":"hi"}},
          {"update_id":11,"message":{"message_id":2,"chat":{"id":-100,"type":"supergroup","title":"Source"},"from":{"is_bot":true},"text":"bot"}},
          {"update_id":12,"message":{"message_id":3,"chat":{"id":5,"type":"private","first_name":"Me"},"text":"x"}},
          {"update_id":13,"channel_post":{"message_id":4,"chat":{"id":-200,"type":"channel","title":"News"},"text":"post"}},
          {"update_id":14,"message":{"message_id":5,"chat":{"id":-100,"type":"supergroup","title":"Source"},"new_chat_members":[{}]}},
          {"update_id":15,"my_chat_member":{"chat":{"id":-300,"type":"group","title":"Mine"}}}
        ]""",
    )

    @Test fun findsGroupsAndChannelsButNotPrivateChats() {
        assertEquals(listOf(-100L, -200L, -300L), TelegramRules.chats(updates).map { it.id })
        assertEquals("News", TelegramRules.chats(updates)[1].title)
    }

    @Test fun lastUpdateId() {
        assertEquals(15L, TelegramRules.lastUpdateId(updates))
        assertNull(TelegramRules.lastUpdateId(JSONArray()))
    }

    @Test fun relaysOnlyRealPostsFromChosenSources() {
        assertEquals(listOf(-100L to 1L, -200L to 4L), TelegramRules.toRelay(updates, setOf(-100L, -200L)))
        assertTrue(TelegramRules.toRelay(updates, setOf(-300L)).isEmpty())
    }

    @Test fun queueRoundTrip() {
        val q = listOf(QueuedPost("a"), QueuedPost("b", "content://v/1"))
        assertEquals(q, TelegramRules.decodeQueue(TelegramRules.encodeQueue(q)))
        assertTrue(TelegramRules.decodeQueue("not json").isEmpty())
        assertTrue(TelegramRules.decodeQueue(null).isEmpty())
    }

    @Test fun pushRefusesEmptyAndFull() {
        assertNull(TelegramRules.push(emptyList(), QueuedPost("  ")))
        assertEquals(1, TelegramRules.push(emptyList(), QueuedPost("x"))!!.size)
        assertEquals(1, TelegramRules.push(emptyList(), QueuedPost("", "uri"))!!.size)
        assertNull(TelegramRules.push(List(TelegramRules.MAX_QUEUE) { QueuedPost("x") }, QueuedPost("y")))
    }

    @Test fun dailyAlarmOnlyRemindsAndNeverAuthorizesPublishing() {
        assertTrue(TelegramRules.dailyReminder(true)!!.contains("Nothing was sent"))
        assertTrue(TelegramRules.dailyReminder(true)!!.contains("tap Post next now"))
        assertNull(TelegramRules.dailyReminder(false))
    }

    @Test fun tokenShape() {
        assertTrue(TelegramRules.validToken("123456789:AAHdqTcvCH1vGWJxfSeofSAs0K5PALDsaw0"))
        assertFalse(TelegramRules.validToken("hello"))
        assertFalse(TelegramRules.validToken("123:short"))
    }
}
