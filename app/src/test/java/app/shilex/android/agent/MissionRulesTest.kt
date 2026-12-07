package app.shilex.android.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MissionRulesTest {
    private val plan = """Sure: [{"step":"Find top 5 channels","role":"Researcher"},{"step":"Write 10 titles","role":"creator"},
        {"step":"Make a weekly schedule","role":"unknown"},{"step":"","role":"writer"}]"""

    @Test fun parsesPlanWithRolesAndSkipsEmptySteps() {
        val steps = MissionRules.parsePlan(plan)
        assertEquals(3, steps.size)
        assertEquals(listOf(Role.Researcher, Role.Creator, Role.Planner), steps.map { it.role })
        assertTrue(MissionRules.parsePlan("no json").isEmpty())
        assertTrue(MissionRules.parsePlan("[{broken").isEmpty())
    }

    @Test fun planIsCapped() {
        val many = (1..12).joinToString(",", "[", "]") { """{"step":"s$it","role":"writer"}""" }
        assertEquals(MissionRules.MAX_STEPS, MissionRules.parsePlan(many).size)
    }

    @Test fun stepsRunInOrderAndSeeEarlierResults() {
        var m = Mission("1", "Start a cooking channel", MState.Running, MissionRules.parsePlan(plan))
        assertEquals(0, MissionRules.nextIndex(m))
        m = MissionRules.withResult(m, 0, "  Channel A, B  ")
        assertEquals(1, MissionRules.nextIndex(m))
        val prompt = MissionRules.stepPrompt(m, 1)
        assertTrue(prompt.contains("Channel A, B"))
        assertTrue(prompt.contains("Write 10 titles"))
        assertTrue(prompt.contains("Overall goal: Start a cooking channel"))
        m = MissionRules.withResult(MissionRules.withResult(m, 1, "t"), 2, "s")
        assertNull(MissionRules.nextIndex(m))
        assertTrue(MissionRules.summaryPrompt(m).contains("Channel A, B"))
    }

    @Test fun resultsAreCut() {
        val m = Mission("1", "g", MState.Running, listOf(MStep("a", Role.Writer)))
        assertEquals(MissionRules.MAX_RESULT, MissionRules.withResult(m, 0, "x".repeat(5000)).steps[0].result!!.length)
    }

    @Test fun savesAndLoadsMissions() {
        val m = Mission("id1", "Goal one", MState.Running, listOf(MStep("a", Role.Coder, "done"), MStep("b", Role.Writer)), "sum", 1, 5L)
        val back = MissionRules.decode(MissionRules.encode(listOf(m)))
        assertEquals(m, back[0])
        assertTrue(MissionRules.decode("junk").isEmpty())
        assertEquals(MState.Failed, MissionRules.decode("""[{"id":"x","goal":"g","state":"???"}]""")[0].state)
    }

    @Test fun picksByWordsOrNewest() {
        val a = Mission("1", "YouTube cooking channel plan", MState.Done, createdAt = 1)
        val b = Mission("2", "Shop launch plan", MState.Running, createdAt = 2)
        assertEquals("2", MissionRules.pick(listOf(a, b), "")!!.id)
        assertEquals("1", MissionRules.pick(listOf(a, b), "cooking plan")!!.id)
        assertNull(MissionRules.pick(listOf(a, b), "zzz"))
    }

    @Test fun progressWords() {
        val m = Mission("1", "g", MState.Running, listOf(MStep("a", Role.Writer, "r"), MStep("b", Role.Writer)))
        assertEquals("step 2 of 2", MissionRules.progress(m))
        assertTrue(m.active)
        assertEquals(false, m.copy(state = MState.Done).active)
        assertEquals("planning", MissionRules.progress(m.copy(state = MState.Planning)))
    }

    @Test fun statusLineShowsProgress() {
        val steps = MissionRules.parsePlan(plan)
        var m = Mission("1", "g", MState.Running, steps)
        assertEquals("Kaam chal raha hai: step 1 / 3", MissionRules.statusLine(m))
        m = MissionRules.withResult(m, 0, "x")
        assertEquals("Kaam chal raha hai: step 2 / 3", MissionRules.statusLine(m))
        assertEquals("Plan bana raha hai", MissionRules.statusLine(m.copy(state = MState.Planning)))
        assertEquals("Ho gaya", MissionRules.statusLine(m.copy(state = MState.Done)))
        assertEquals("Roka gaya", MissionRules.statusLine(m.copy(state = MState.Cancelled)))
        assertTrue(MissionRules.statusLine(m.copy(state = MState.Failed)).startsWith("Ruk gaya"))
    }
}
