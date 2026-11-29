package com.veer.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VeerMemoryCommandParseTest {
    @Test fun parsesSaveCommandsInHinglishEnglishAndHindi() {
        assertEquals(VeerMemoryCommand.Save("meri chai bina cheeni"), parseMemoryCommand("Yaad rakho meri chai bina cheeni"))
        assertEquals(VeerMemoryCommand.Save("I like tea"), parseMemoryCommand("remember that I like tea"))
        assertEquals(VeerMemoryCommand.Save("meeting kal hai"), parseMemoryCommand("याद रखो: meeting kal hai"))
    }

    @Test fun parsesForgetCommand() {
        assertEquals(VeerMemoryCommand.Forget("I like tea"), parseMemoryCommand("bhool jao I like tea"))
    }

    @Test fun ignoresOrdinaryChatAndEmptyNotes() {
        assertNull(parseMemoryCommand("kya tum yaad rakho sakte ho?"))
        assertNull(parseMemoryCommand("remember"))
        assertNull(parseMemoryCommand("forgetful logon ke liye tips"))
    }
}
