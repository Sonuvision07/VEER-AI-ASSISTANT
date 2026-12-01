package com.veer.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VeerAlarmTimerTest {
    private fun timer(text: String, seconds: Int) =
        assertEquals(text, VeerClockCommand.Timer(seconds), VeerAlarmTimer.parse(text))

    private fun alarm(text: String, hour: Int, minute: Int = 0) =
        assertEquals(text, VeerClockCommand.Alarm(hour, minute), VeerAlarmTimer.parse(text))

    private fun needsDetail(text: String) =
        assertTrue(text, VeerAlarmTimer.parse(text) is VeerClockCommand.NeedsDetail)

    @Test fun parsesTimers() {
        timer("10 minute ka timer lagao", 600)
        timer("Veer, 5 min timer", 300)
        timer("set a timer for 30 seconds", 30)
        timer("set a 2 minute timer", 120)
        timer("1 ghanta 30 minute ka timer lagao", 5400)
        timer("ek minute ka timer laga do", 60)
        timer("10 मिनट का टाइमर लगाओ।", 600)
        timer("2 घंटे का टाइमर", 7200)
    }

    @Test fun parsesAlarms() {
        alarm("subah 7 baje alarm lagao", 7)
        alarm("shaam 6:30 baje ka alarm laga do", 18, 30)
        alarm("raat 10 baje alarm lagao", 22)
        alarm("raat 12 baje alarm lagao", 0)
        alarm("raat 2 baje alarm lagao", 2)
        alarm("dopahar 12 baje alarm lagao", 12)
        alarm("dopahar 2 baje alarm lagao", 14)
        alarm("set an alarm for 7:30 a.m.", 7, 30)
        alarm("alarm 12 am", 0)
        alarm("alarm lagao 18:45", 18, 45)
        alarm("सुबह 7 बजे का अलार्म लगाओ", 7)
        alarm("shaam 6 pm alarm", 18)
    }

    @Test fun asksWhenTimeIsUnclearOrInvalid() {
        listOf(
            "timer lagao", "alarm lagao", "7 baje alarm lagao", "kal subah 7 baje alarm lagao",
            "0 minute ka timer", "25 ghante ka timer lagao", "alarm 13 pm", "alarm 10:75 am",
            "subah 7 pm alarm", "shaam 12 baje alarm lagao", "subah 18 baje alarm lagao"
        ).forEach(::needsDetail)
    }

    @Test fun leavesEverythingElseToTheAi() {
        listOf(
            "alarm mat lagao", "timer band karo", "alarm 5", "10 minute ruko",
            "timer kaise lagate hain", "alarm ka sound badlo", "fire alarm kya hota hai", "hello"
        ).forEach { assertNull("Expected AI to handle: $it", VeerAlarmTimer.parse(it)) }
    }

    @Test fun describesRequestForApproval() {
        assertEquals("1 ghante 30 minute ka timer", VeerAlarmTimer.describe(VeerClockCommand.Timer(5400)))
        assertEquals("12:05 AM ka alarm", VeerAlarmTimer.describe(VeerClockCommand.Alarm(0, 5)))
        assertEquals("6:30 PM ka alarm", VeerAlarmTimer.describe(VeerClockCommand.Alarm(18, 30)))
    }
}
