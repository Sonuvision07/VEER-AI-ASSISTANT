package app.shilex.android.tools

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CalcTest {
    private fun calc(s: String) = Calc.evaluate(s)?.let { Calc.show(it) }

    @Test
    fun followsOperatorOrderAndBrackets() {
        assertEquals("14", calc("2+3*4"))
        assertEquals("20", calc("(2+3)*4"))
        assertEquals("256", calc("2^2^3"))
        assertEquals("-5", calc("-2-3"))
        assertEquals("0.3", calc("0.1+0.2"))
    }

    @Test
    fun handlesPercentAndFormatting() {
        assertEquals("100", calc("20%*500"))
        assertEquals("225", calc("1250*18/100"))
        assertEquals("1234567.5", calc("1,234,567.5"))
        assertEquals("3.33333333333", calc("10/3"))
        assertEquals("256", calc("16×16"))
    }

    @Test
    fun badInputIsNull() {
        assertNull(calc("5/0"))
        assertNull(calc("2+"))
        assertNull(calc("(2+3"))
        assertNull(calc("abc"))
        assertNull(calc("1.2.3"))
        assertNull(calc(""))
    }
}
