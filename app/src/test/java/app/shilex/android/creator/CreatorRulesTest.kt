package app.shilex.android.creator

import app.shilex.android.agent.MState
import app.shilex.android.agent.Mission
import app.shilex.android.agent.MissionRules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CreatorRulesTest {
    @Test fun platforms() {
        assertEquals("YouTube Shorts", CreatorRules.platform("Shorts"))
        assertEquals("Instagram Reels", CreatorRules.platform("reels"))
        assertEquals("YouTube", CreatorRules.platform("whatever"))
    }

    @Test fun promptsCarryTheInputAndTheHonestyRules() {
        assertTrue(CreatorRules.trendingPrompt("budget travel", "YouTube").contains("budget travel"))
        assertTrue(CreatorRules.trendingPrompt("x", "YouTube").contains("never invent"))
        assertTrue(CreatorRules.competitorPrompt("cooking", "Nisha Madhulika").contains("Nisha Madhulika"))
        assertFalse(CreatorRules.competitorPrompt("cooking", "").contains("the user named"))
        assertTrue(CreatorRules.scriptPrompt("chai ki dukaan", 3, "").contains("about 3 minute"))
        assertTrue(CreatorRules.uploadPrompt("My title", "topic").contains("checklist"))
        assertTrue(CreatorRules.reviewPrompt("views 100").contains("Never promise"))
    }

    @Test fun thumbnailTextIsCutAndOptional() {
        assertTrue(CreatorRules.thumbnailPrompt("", "a man at a tea stall").contains("No text"))
        val long = CreatorRules.thumbnailPrompt("x".repeat(100), "scene")
        assertFalse(long.contains("x".repeat(31)))
    }

    @Test fun clipboardHasTitleThenDescription() {
        assertEquals("T\n\nD", CreatorRules.clipboardText(" T ", " D "))
        assertEquals("T", CreatorRules.clipboardText("T", ""))
        assertEquals("", CreatorRules.clipboardText("", ""))
    }

    @Test fun pipelineMissionHasItsOwnSixStepPlan() {
        val goal = MissionRules.PIPELINE_PREFIX + "street food in Jaipur"
        assertTrue(MissionRules.isPipeline(goal))
        assertTrue(MissionRules.planPrompt(goal).contains("street food in Jaipur"))
        val plan = MissionRules.parsePlan(
            """[{"step":"a","role":"researcher"},{"step":"b","role":"researcher"},{"step":"c","role":"analyst"},{"step":"d","role":"writer"},{"step":"e","role":"creator"},{"step":"f","role":"planner"}]""",
        )
        assertEquals(6, plan.size)
        assertTrue(MissionRules.pipelineSummaryPrompt(Mission("1", goal, MState.Running, plan)).contains("video banao"))
        assertTrue(MissionRules.summaryLimit(goal) > MissionRules.MAX_RESULT)
    }
}
