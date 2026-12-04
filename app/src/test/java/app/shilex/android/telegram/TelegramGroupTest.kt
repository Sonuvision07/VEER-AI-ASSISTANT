package app.shilex.android.telegram

import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TelegramGroupTest {
    private val updates = JSONArray(
        """[
          {"update_id":1,"message":{"message_id":1,"chat":{"id":-1},"new_chat_members":[{"first_name":"Ravi","is_bot":false},{"first_name":"B","is_bot":true}]}},
          {"update_id":2,"message":{"message_id":2,"chat":{"id":-1},"from":{"id":7,"is_bot":false},"text":"join https://spam.example"}},
          {"update_id":3,"message":{"message_id":3,"chat":{"id":-1},"from":{"id":8,"is_bot":false},"text":"hello"}},
          {"update_id":4,"message":{"message_id":4,"chat":{"id":-1},"from":{"id":9,"is_bot":false},"text":"@VeerBot fees kitni hai?"}},
          {"update_id":5,"message":{"message_id":5,"chat":{"id":-1},"from":{"id":9,"is_bot":false},"text":"thanks","reply_to_message":{"from":{"username":"veerbot"}}}},
          {"update_id":6,"message":{"message_id":6,"chat":{"id":-2},"from":{"id":9,"is_bot":false},"text":"@VeerBot hi"}},
          {"update_id":7,"message":{"message_id":7,"chat":{"id":-1},"from":{"id":9,"is_bot":false},"text":"see","entities":[{"type":"text_link"}]}}
        ]""",
    )
    private val groups = setOf(-1L)

    @Test fun welcomesPeopleNotBots() = assertEquals(listOf(TelegramRules.Member(-1, "Ravi")), TelegramRules.newMembers(updates, groups))

    @Test fun findsLinks() = assertEquals(listOf(2L, 7L), TelegramRules.links(updates, groups).map { it.message })

    @Test fun answersOnlyWhenAddressedInOwnGroups() {
        val q = TelegramRules.questions(updates, groups, "VeerBot")
        assertEquals(listOf(4L, 5L), q.map { it.message })
        assertEquals("fees kitni hai?", q[0].text)
    }

    @Test fun welcomeTemplate() {
        assertEquals("Hi Ravi!", TelegramRules.welcome("Hi {name}!", "Ravi"))
        assertEquals("Welcome, Ravi!", TelegramRules.welcome("", "Ravi"))
    }

    @Test fun splitsPosts() {
        val posts = TelegramRules.splitPosts("First post here\nline 2\n---\nSecond post here\n---\n\n---\nok")
        assertEquals(listOf("First post here\nline 2", "Second post here"), posts)
    }

    @Test fun promptsMentionTopicAndRules() {
        val p = TelegramRules.contentPrompt("cricket", "Hindi", 3, listOf("old post"))
        assertTrue(p.contains("cricket") && p.contains("Hindi") && p.contains("old post"))
        assertFalse(TelegramRules.faqPrompt("fees 500", "kitni?").isEmpty())
    }
}
