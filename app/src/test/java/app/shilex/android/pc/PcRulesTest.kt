package app.shilex.android.pc

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PcRulesTest {
    @Test fun onlyPlainHttpsAddressesAreAccepted() {
        assertEquals("https://my-pc.tail1234.ts.net", PcRules.cleanUrl(" https://my-pc.tail1234.ts.net/ "))
        assertNull(PcRules.cleanUrl("http://192.168.1.5:8766"))
        assertNull(PcRules.cleanUrl("https://user:pw@host.net"))
        assertNull(PcRules.cleanUrl("https://"))
        assertNull(PcRules.cleanUrl("https://a b.net"))
        assertNull(PcRules.cleanUrl("my-pc"))
    }

    @Test fun readsTextAndFileReplies() {
        val json = """{"replies":[{"type":"text","text":"PC locked."},{"type":"file","name":"../shot 1.png","b64":"aGk="},{"type":"other"}]}"""
        val r = PcRules.parseReplies(json)
        assertEquals(2, r.size)
        assertEquals("PC locked.", (r[0] as PcReply.Text).text)
        val f = r[1] as PcReply.File
        assertEquals(".._shot_1.png", f.name)
        assertEquals("hi", String(f.bytes))
    }

    @Test fun junkGivesNothing() {
        assertTrue(PcRules.parseReplies("junk").isEmpty())
        assertTrue(PcRules.parseReplies("""{"replies":[{"type":"file","name":"a","b64":"%%%"}]}""").isEmpty())
        assertTrue(PcRules.friendlyError(401).contains("token"))
    }
}
