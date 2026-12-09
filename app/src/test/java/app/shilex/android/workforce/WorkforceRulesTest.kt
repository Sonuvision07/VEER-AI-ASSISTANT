package app.shilex.android.workforce

import app.shilex.android.agent.MState
import app.shilex.android.agent.MStep
import app.shilex.android.agent.Mission
import app.shilex.android.agent.MissionRules
import app.shilex.android.agent.Role
import app.shilex.android.task.Capabilities
import app.shilex.android.task.Risk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkforceRulesTest {
    @Test fun tenAgentsEachWithDutyToolsAndAMeasurableResult() {
        assertEquals(10, WorkforceRules.agents.size)
        assertEquals(10, WorkforceRules.agents.map { it.role }.toSet().size)
        WorkforceRules.agents.forEach { a ->
            assertTrue(a.title, a.duty.isNotBlank() && a.deliverable.isNotBlank() && a.tools.isNotEmpty())
            a.handsTo.forEach { assertTrue(WorkforceRules.agent(it) != null) }
        }
    }

    @Test fun noAgentHasUnrestrictedAccess() {
        val real = Capabilities.tools
        assertTrue(WorkforceRules.COMMON.all { it in real })
        val everything = real.size
        WorkforceRules.agents.forEach { a ->
            a.tools.forEach { t ->
                assertTrue("${a.title} lists unknown tool $t", t in real)
                assertTrue("${a.title} may not use $t (${Capabilities.of(t)!!.risk})", Capabilities.of(t)!!.risk <= a.ceiling)
                assertTrue("$t can spend money", Capabilities.of(t)!!.risk != Risk.Financial)
            }
            assertTrue("${a.title} has too many tools", a.tools.size < everything / 2)
        }
        // Different jobs, different tools.
        assertFalse(WorkforceRules.allows(Role.Finance, "whatsapp_send"))
        assertTrue(WorkforceRules.allows(Role.Personal, "whatsapp_send"))
        assertFalse(WorkforceRules.allows(Role.Quality, "pc_command"))
        assertFalse(WorkforceRules.allows(Role.Researcher, "pc_command"))
        assertTrue(WorkforceRules.allows(Role.Coder, "pc_command"))
        assertTrue(WorkforceRules.allows(Role.Finance, "portfolio"))
        assertTrue(WorkforceRules.allows(Role.Security, "emergency_stop"))
        assertTrue(WorkforceRules.allows(Role.Finance, "agent_focus"))
        WorkforceRules.agents.forEach { assertFalse(WorkforceRules.allows(it.role, "book_tickets")); assertFalse(WorkforceRules.allows(it.role, "payment_mode")) }
    }

    @Test fun theControllerPicksTheRightAgentsAndEndsWithQuality() {
        assertEquals(listOf(Role.Coder, Role.Security, Role.Quality), WorkforceRules.assign("Team: ek python script banao"))
        val yt = WorkforceRules.assign("Team: youtube channel ke liye video ideas")
        assertEquals(Role.Creator, yt.first())
        assertEquals(Role.Quality, yt.last())
        assertEquals(listOf(Role.Researcher, Role.Quality), WorkforceRules.assign("Team: kuch bhi"))
        assertTrue(WorkforceRules.assign("Team: invest in stock portfolio and business pricing code app").size <= 5)
        assertTrue(WorkforceRules.assign("x").count { it == Role.Quality } == 1)
        assertTrue(WorkforceRules.isTeam("Team: x"))
        assertFalse(WorkforceRules.isTeam("Research x"))
    }

    @Test fun planPromptsAndFallbackAlwaysEndWithQuality() {
        val p = WorkforceRules.planPrompt("Team: ek dukaan ka plan")
        assertTrue(p.contains("quality") && p.contains("finance") && p.contains("ONE agent"))
        val plan = WorkforceRules.fallbackPlan("Team: dukaan ka business plan")
        assertEquals(Role.Quality, plan.last().role)
        assertTrue(plan.size >= 2)
        val parsed = MissionRules.parsePlan("""[{"step":"a","role":"finance"},{"step":"b","role":"security"}]""")
        assertEquals(listOf(Role.Finance, Role.Security), parsed.map { it.role })
        val fixed = WorkforceRules.withQuality(parsed, "Team: g")
        assertEquals(Role.Quality, fixed.last().role)
        assertEquals(3, fixed.size)
        assertEquals(WorkforceRules.MAX_TEAM_STEPS, WorkforceRules.withQuality(List(9) { MStep("s", Role.Writer) }, "Team: g").size)
        assertEquals(Role.Finance, Role.of("finance"))
        assertTrue(MissionRules.planPrompt("Team: g").contains("Mission Controller"))
        assertTrue(MissionRules.planPrompt("g").contains("specialist role"))
    }

    @Test fun everyAgentHasAResultCheck() {
        assertTrue(WorkforceRules.measure(Role.Researcher, "Inflation was 5.1% in 2024 and 4.8% in 2025, according to the official RBI report. ".repeat(3)).first)
        assertFalse(WorkforceRules.measure(Role.Researcher, "It is going up a lot these days, many people say so.".repeat(4)).first)
        assertTrue(WorkforceRules.measure(Role.Coder, "Here is code:\n```python\ndef add(a, b):\n    return a + b\n```\nTest it with add(1,2) and expect 3, then run again.").first)
        assertFalse(WorkforceRules.measure(Role.Coder, "Just write a function that adds numbers, it is easy to do and I think it works fine.").first)
        assertTrue(WorkforceRules.measure(Role.Business, "1. Cut price by 5%\n2. Call 10 old customers\n3. Offer 2 combos at Rs 99").first)
        assertFalse(WorkforceRules.measure(Role.Business, "Do better marketing and sell more.").first)
        assertTrue(WorkforceRules.measure(Role.Finance, "Income 50000, expense 32000, saving 18000. Risk: income may fall.").first)
        assertFalse(WorkforceRules.measure(Role.Finance, "Income 50000 and expense 32000.").first)
        assertTrue(WorkforceRules.measure(Role.Quality, "VERDICT: PASS. All steps agree with the goal.").first)
        assertFalse(WorkforceRules.measure(Role.Quality, "Looks fine to me.").first)
        assertTrue(WorkforceRules.measure(Role.Security, "This message is risky (scam). Do not click the link and block the number.").first)
        assertTrue(WorkforceRules.measure(Role.Learning, "- Day 1 basics\n- Day 2 practice\n- Day 3 test, about 1 hour each").first)
        assertTrue(WorkforceRules.measure(Role.System, "1. Install Docker\n2. Pull the models\n3. Verify the server answers").first)
        assertTrue(WorkforceRules.measure(Role.Personal, "Kal subah 7 baje uthna aur doodh lana.").first)
        assertTrue(WorkforceRules.measure(Role.Creator, "Hook: aaj ka sach. Title: 5 galtiyan. Script follows. Call to action: subscribe. ".repeat(3)).first)
        assertFalse(WorkforceRules.measure(Role.Writer, "ok").first)
        assertTrue(WorkforceRules.measure(Role.Researcher, "x").second.isNotEmpty())
    }

    @Test fun stepsRetryOnceThenAreFlaggedAndKeepTheirResult() {
        val steps = listOf(MStep("Research prices", Role.Researcher), MStep("Test", Role.Quality))
        var m = Mission("1", "Team: g", MState.Running, steps)
        m = WorkforceRules.withRetry(m, 0, "it needs a source")
        assertEquals(1, m.steps[0].tries)
        assertNull(m.steps[0].result)
        assertTrue(WorkforceRules.stepPrompt(m, 0).contains("rejected: it needs a source"))
        assertTrue(WorkforceRules.stepPrompt(m, 0).contains("Your result must be"))
        assertTrue(WorkforceRules.stepPrompt(m, 0).contains("Quality Agent works after you"))
        m = WorkforceRules.withMeasured(m, 0, "  weak answer  ", ok = false)
        assertEquals("weak answer", m.steps[0].result)
        assertEquals(false, m.steps[0].ok)
        assertEquals(2, m.steps[0].tries)
        assertEquals(1, MissionRules.nextIndex(m))
        assertTrue(WorkforceRules.stepPrompt(m, 1).contains("Research Agent did"))
        m = WorkforceRules.withMeasured(m, 1, "VERDICT: FAIL, sources missing", ok = true)
        assertEquals(false, WorkforceRules.verdict(m))
        assertTrue(WorkforceRules.summaryPrompt(m).contains("did NOT fully meet its check"))
        assertTrue(WorkforceRules.summaryPrompt(m).contains("FAIL"))
        assertNull(WorkforceRules.verdict(Mission("2", "g", MState.Running, steps)))
    }

    @Test fun stepFlagsSurviveStorageAndOldMissionsStillLoad() {
        val m = Mission("1", "Team: g", MState.Running, listOf(MStep("a", Role.Finance, "res", true, 2, "")), checked = true)
        val back = MissionRules.decode(MissionRules.encode(listOf(m))).single().steps.single()
        assertEquals(Role.Finance, back.role)
        assertEquals(true, back.ok)
        assertEquals(2, back.tries)
        val old = """[{"id":"x","goal":"g","state":"Running","steps":[{"t":"s","r":"writer","x":"r"}]}]"""
        val s = MissionRules.decode(old).single().steps.single()
        assertNull(s.ok)
        assertEquals(0, s.tries)
        assertEquals("", s.note)
    }

    @Test fun historyIsCountedPerAgentAndSurvivesStorage() {
        val log = listOf(
            LogEntry("finance", "g", "s1", true, 1, 1), LogEntry("finance", "g", "s2", false, 2, 2),
            LogEntry("coder", "g", "s3", true, 1, 3), LogEntry("finance", "g", "s4", true, 2, 4),
        )
        val s = WorkforceRules.stats(log, Role.Finance)
        assertEquals(3, s.tasks); assertEquals(2, s.passed); assertEquals(2, s.retried); assertEquals(66, s.ratePct)
        assertEquals(0, WorkforceRules.stats(log, Role.Security).ratePct)
        assertEquals(log, WorkforceRules.decode(WorkforceRules.encode(log)))
        assertEquals(WorkforceRules.MAX_LOG, WorkforceRules.decode(WorkforceRules.encode(List(300) { LogEntry("coder", "g", "s", true, 1, it.toLong()) })).size)
        assertTrue(WorkforceRules.decode("bad").isEmpty())
        assertTrue(WorkforceRules.describe(WorkforceRules.agent(Role.Finance)!!, s).contains("66%"))
        assertEquals(Role.Creator, WorkforceRules.find("Content")?.role ?: Role.Creator)
        assertEquals(Role.Finance, WorkforceRules.find("Finance Agent")?.role)
        assertNull(WorkforceRules.find("boss"))
    }

    @Test fun focusLimitsTheLiveAssistantForAWhileThenLifts() {
        AgentScope.set(null)
        assertNull(AgentScope.refusal("whatsapp_send", 1000))
        AgentScope.set(Role.Finance, 1000)
        assertNull(AgentScope.refusal("portfolio", 2000))
        assertNull(AgentScope.refusal("emergency_stop", 2000))
        assertTrue(AgentScope.refusal("whatsapp_send", 2000)!!.contains("Finance Agent"))
        assertEquals(Role.Finance, AgentScope.current(2000))
        assertNull(AgentScope.refusal("whatsapp_send", 1000 + WorkforceRules.SCOPE_MINUTES * 60_000L + 1))
        assertNull(AgentScope.current(1000 + WorkforceRules.SCOPE_MINUTES * 60_000L + 1))
        AgentScope.set(null)
        assertNull(AgentScope.refusal("whatsapp_send"))
    }
}
