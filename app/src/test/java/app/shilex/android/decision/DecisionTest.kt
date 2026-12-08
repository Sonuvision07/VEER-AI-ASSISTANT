package app.shilex.android.decision

import app.shilex.android.task.Risk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DecisionTest {
    private val risks = mapOf("set_alarm" to Risk.Low, "whatsapp_send" to Risk.High, "payment_mode" to Risk.Financial, "get_weather" to Risk.Low, "web_search" to Risk.Medium, "deep_research" to Risk.Medium)
    private val riskOf = { t: String -> risks[t] }

    @Test fun modelTier() {
        assertEquals(Tier.Fast, DecisionRules.tier("subah 6 ka alarm laga do", false))
        assertEquals(Tier.Deep, DecisionRules.tier("compare these two business plans and tell me the risks", false))
        assertEquals(Tier.Standard, DecisionRules.tier("is photo me kya likha hai bata do mujhe please", true))
        assertEquals(Tier.Deep, DecisionRules.tier("x".repeat(401), false))
    }

    @Test fun simpleRequestUsesATool() {
        val d = DecisionRules.decide("kal ka mausam batao", false, riskOf)
        assertEquals(Route.UseTool, d.route)
        assertEquals(listOf("get_weather"), d.tools)
        assertEquals(Ask.None, d.permission)
    }

    @Test fun bigRequestBecomesAMission() {
        val d = DecisionRules.decide("mere competitors ki poori research karo aur report banao", false, riskOf)
        assertEquals(Route.Mission, d.route)
        assertEquals(Tier.Deep, d.tier)
        assertTrue(DecisionRules.render(d).contains("background mission"))
    }

    @Test fun permissionFollowsTheRiskiestTool() {
        assertEquals(Ask.Confirm, DecisionRules.decide("Rahul ko whatsapp pe bhejo ki late hu", false, riskOf).permission)
        assertEquals(Ask.AllowTap, DecisionRules.decide("Rahul ko 500 upi payment karo", false, riskOf).permission)
        assertEquals(Ask.Tell, DecisionRules.permission(listOf(Risk.Low, Risk.Medium)))
        assertEquals(Ask.None, DecisionRules.permission(emptyList()))
    }

    @Test fun orderPutsUrgentAndHarmlessFirstUnlessUserSetIt() {
        val tasks = listOf("Rahul ko whatsapp bhejo", "abhi ek alarm lagao", "kal ka mausam")
        assertEquals(listOf("abhi ek alarm lagao", "kal ka mausam", "Rahul ko whatsapp bhejo"), DecisionRules.order(tasks, { t -> DecisionRules.tools(t).mapNotNull(riskOf).maxOrNull() }.let { f -> { x: String -> risks[x] } }, false))
        assertEquals(tasks, DecisionRules.order(tasks, riskOf, true))
        val d = DecisionRules.decide("pehle whatsapp bhejo phir alarm lagao", false, riskOf)
        assertEquals("whatsapp bhejo", d.order.first().removePrefix("pehle ").trim())
    }

    @Test fun stopRules() {
        assertNull(DecisionRules.shouldStop(1, 3, 1000, paused = false, frozen = false))
        assertTrue(DecisionRules.shouldStop(3, 3, 1000, false, false)!!.contains("failed"))
        assertTrue(DecisionRules.shouldStop(0, 12, 1000, false, false)!!.contains("steps"))
        assertTrue(DecisionRules.shouldStop(0, 1, 11 * 60_000L, false, false)!!.contains("minutes"))
        assertTrue(DecisionRules.shouldStop(0, 0, 0, true, false)!!.contains("paused"))
        assertTrue(DecisionRules.shouldStop(0, 0, 0, false, true)!!.contains("emergency"))
    }

    @Test fun tooShortAsksTheUser() {
        assertEquals(Route.AskUser, DecisionRules.decide("kar do", false, riskOf).route)
        assertEquals(Route.AnswerNow, DecisionRules.decide("India ki rajdhani kya hai bata do", false, riskOf).route)
    }
}
