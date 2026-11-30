package com.veer.assistant

import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VeerInstantAnswersTest {
    private val now = LocalDateTime.of(2026, 11, 30, 22, 5)

    private fun ask(text: String) = VeerInstantAnswers.answer(text, now)

    @Test fun answersTimeDateAndDay() {
        assertEquals("Boss, abhi 10:05 PM ho rahe hain.", ask("Veer time kya hua hai?"))
        assertEquals("Boss, abhi 10:05 PM ho rahe hain.", ask("कितने बजे हैं"))
        assertEquals("Boss, aaj 30 November 2026 hai.", ask("Aaj ki date kya hai"))
        assertEquals("Boss, aaj Monday hai.", ask("aaj kaun sa din hai?"))
    }

    @Test fun calculatesWithPrecedenceBracketsAndSpokenWords() {
        assertEquals("Boss, jawab hai 14.", ask("2 + 3 * 4"))
        assertEquals("Boss, jawab hai 300.", ask("(1200 + 300) / 5"))
        assertEquals("Boss, jawab hai 100.", ask("25 into 4 kitna hota hai?"))
        assertEquals("Boss, jawab hai 20.", ask("5x4"))
        assertEquals("Boss, jawab hai 0.3.", ask("calculate 0.1 + 0.2"))
        assertEquals("Boss, jawab hai 100001.", ask("1,00,000 plus 1"))
        assertEquals("Boss, jawab hai 0.33333333.", ask("what is 1 / 3"))
        assertEquals("Boss, jawab hai -1.", ask("2 - 3"))
    }

    @Test fun calculatesPercentagesInBothLanguages() {
        assertEquals("Boss, 500 ka 18% = 90.", ask("500 ka 18%"))
        assertEquals("Boss, 200 ka 15% = 30.", ask("15 percent of 200"))
    }

    @Test fun reportsDivisionByZero() {
        assertEquals("Boss, zero se divide nahi kar sakte.", ask("10 / 0"))
    }

    @Test fun leavesEverythingElseToTheAi() {
        listOf(
            "", "hello", "x", "open youtube", "time management tips do", "date plan banao",
            "42", "-5", "24/7", "2-3", "30-11-2026", "iphone 15 plus", "12 34 + 1",
            "2 +", "(2 + 3", "1..2 + 1", "2 ** 3", "5 plus point batao"
        ).forEach { assertNull("Expected AI to handle: $it", ask(it)) }
    }
}
