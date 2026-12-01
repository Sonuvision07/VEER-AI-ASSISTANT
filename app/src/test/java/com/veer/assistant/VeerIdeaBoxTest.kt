package com.veer.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VeerIdeaBoxTest {
    @Test fun parsesTypedAndSpokenAddCommands() {
        val expected = VeerIdeaCommand.Add("Cooking channel")
        assertEquals(expected, VeerIdeaBox.parse("idea: Cooking channel"))
        assertEquals(expected, VeerIdeaBox.parse("Veer idea save karo Cooking channel"))
        assertEquals(expected, VeerIdeaBox.parse("save idea: Cooking channel"))
        assertEquals(VeerIdeaCommand.Add("नया वीडियो"), VeerIdeaBox.parse("आइडिया सेव करो नया वीडियो"))
        assertEquals(VeerIdeaCommand.Add(""), VeerIdeaBox.parse("idea:"))
    }

    @Test fun parsesShowAndDelete() {
        assertEquals(VeerIdeaCommand.Show, VeerIdeaBox.parse("Mere ideas dikhao."))
        assertEquals(VeerIdeaCommand.Delete(2), VeerIdeaBox.parse("idea 2 delete karo"))
        assertEquals(VeerIdeaCommand.Delete(3), VeerIdeaBox.parse("Delete idea 3"))
        assertEquals(VeerIdeaCommand.Delete(0), VeerIdeaBox.parse("delete idea 99999999999"))
    }

    @Test fun leavesQuestionsToTheAi() {
        listOf(
            "naya idea do", "idea do youtube ke liye", "save ideas kaise karein",
            "save ideal weight chart", "delete idea", "mujhe ek idea: chahiye", "hello"
        ).forEach { assertNull("Expected AI to handle: $it", VeerIdeaBox.parse(it)) }
    }

    @Test fun addsListsAndDeletes() {
        var ideas = VeerIdeaBox.apply(emptyList(), VeerIdeaCommand.Add("One")).ideas
        ideas = VeerIdeaBox.apply(ideas, VeerIdeaCommand.Add("Two")).ideas
        assertEquals("Boss, aapke ideas:\n1. One\n2. Two", VeerIdeaBox.apply(ideas, VeerIdeaCommand.Show).reply)
        assertEquals(listOf("Two"), VeerIdeaBox.apply(ideas, VeerIdeaCommand.Delete(1)).ideas)
    }

    @Test fun keepsListUnchangedWhenRequestCannotBeDone() {
        val ideas = listOf("One")
        listOf(
            VeerIdeaCommand.Add(""),
            VeerIdeaCommand.Add("one"),
            VeerIdeaCommand.Add("a".repeat(VeerIdeaBox.MAX_IDEA_CHARS + 1)),
            VeerIdeaCommand.Delete(0),
            VeerIdeaCommand.Delete(2)
        ).forEach { assertEquals(ideas, VeerIdeaBox.apply(ideas, it).ideas) }
        val full = List(VeerIdeaBox.MAX_IDEAS) { "idea $it" }
        val result = VeerIdeaBox.apply(full, VeerIdeaCommand.Add("extra"))
        assertEquals(full, result.ideas)
        assertTrue(result.reply.contains("full"))
    }
}
