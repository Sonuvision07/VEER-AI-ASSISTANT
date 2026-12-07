package app.shilex.android.brain

import app.shilex.android.agent.MState
import app.shilex.android.agent.MStep
import app.shilex.android.agent.Mission
import app.shilex.android.agent.MissionRules
import app.shilex.android.agent.Role
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BrainV2Test {
    @Test fun nextModelWhenBusyMissingOrBroken() {
        listOf(404, 408, 429, 500, 503).forEach { assertTrue("$it", BrainRules.shouldTryNext(it)) }
        listOf(400, 401, 403).forEach { assertFalse("$it", BrainRules.shouldTryNext(it)) }
    }

    @Test fun modelDiscoveryCannotLoopForever() {
        assertTrue(BrainRules.shouldDiscoverModel(allMissing = true, discoveryAllowed = true))
        assertFalse(BrainRules.shouldDiscoverModel(allMissing = true, discoveryAllowed = false))
        assertFalse(BrainRules.shouldDiscoverModel(allMissing = false, discoveryAllowed = true))
    }

    @Test fun modelChainsDifferInTheirFirstChoice() {
        assertEquals("gemini-flash-latest", BrainRules.TEXT_MODELS.first())
        assertEquals("gemini-pro-latest", BrainRules.DEEP_MODELS.first())
        assertEquals(BrainRules.TEXT_MODELS.toSet(), BrainRules.DEEP_MODELS.toSet())
    }

    @Test fun verdictIsReadFromTheFirstLine() {
        val v = BrainRules.parseVerdict("VERDICT: FALSE\nThe figure is from 2019, not 2024.\nSources:\n- a: https://a")
        assertEquals("FALSE", v.label)
        assertTrue(v.detail.startsWith("The figure is from 2019"))
        assertEquals("MIXED", BrainRules.parseVerdict("verdict: mixed\nx").label)
        val loose = BrainRules.parseVerdict("It seems fine.")
        assertEquals("UNCLEAR", loose.label)
        assertEquals("It seems fine.", loose.detail)
    }

    @Test fun promptsCarryTheirInput() {
        assertTrue(BrainRules.verifyPrompt("Petrol costs 50").contains("Petrol costs 50"))
        assertTrue(BrainRules.thinkPrompt("2+2*3").contains("2+2*3"))
    }

    private val steps = listOf(MStep("a", Role.Researcher, "x"))

    @Test fun reviewAsksForExtraStepsOnlyWhenNeeded() {
        assertTrue(MissionRules.parseReview("""{"ok":true}""").isEmpty())
        assertTrue(MissionRules.parseReview("no idea").isEmpty())
        val more = MissionRules.parseReview("""```json {"ok":false,"more":[{"step":"Check price","role":"analyst"},{"step":"b","role":"writer"},{"step":"c","role":"writer"}]} ```""")
        assertEquals(MissionRules.MAX_REVIEW_STEPS, more.size)
        assertEquals(Role.Analyst, more.first().role)
    }

    @Test fun researchGoalsGetTheirOwnPlanAndLongerReport() {
        val goal = MissionRules.RESEARCH_PREFIX + "electric scooters in India"
        assertTrue(MissionRules.isResearch(goal))
        assertTrue(MissionRules.planPrompt(goal).contains("electric scooters in India"))
        assertTrue(MissionRules.planPrompt(goal).contains("opposing views") || MissionRules.planPrompt(goal).contains("risks"))
        assertTrue(MissionRules.summaryLimit(goal) > MissionRules.summaryLimit("plan my week"))
        assertFalse(MissionRules.isResearch("plan my week"))
    }

    @Test fun checkedFlagSurvivesSaving() {
        val m = Mission("1", "g", MState.Running, steps, checked = true)
        assertTrue(MissionRules.decode(MissionRules.encode(listOf(m))).first().checked)
        assertFalse(MissionRules.decode(MissionRules.encode(listOf(m.copy(checked = false)))).first().checked)
    }
}
