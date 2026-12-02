package app.shilex.android.tools

import org.json.JSONObject
import java.math.BigDecimal
import java.math.MathContext

/** A small exact-enough calculator: + - * / ^ %, brackets, decimals. Pure, so it is unit-tested. */
object Calc {
    /** The value of [text], or null if it isn't a sound expression (or divides by zero). */
    fun evaluate(text: String): Double? {
        val parser = Parser(text.replace(",", "").replace("×", "*").replace("÷", "/").replace(" ", ""))
        return try {
            val value = parser.expression()
            if (parser.atEnd() && value.isFinite()) value else null
        } catch (e: IllegalArgumentException) {
            null
        }
    }

    /** 12.0 -> "12", 0.1+0.2 -> "0.3": no trailing noise. */
    fun show(value: Double): String {
        val rounded = BigDecimal(value).round(MathContext(12)).stripTrailingZeros()
        return if (rounded.scale() <= 0 && rounded.precision() - rounded.scale() <= 18) rounded.toBigInteger().toString() else rounded.toPlainString()
    }

    private class Parser(private val s: String) {
        private var i = 0
        fun atEnd() = i == s.length

        fun expression(): Double {
            var v = term()
            while (i < s.length && (s[i] == '+' || s[i] == '-')) {
                val op = s[i++]
                val r = term()
                v = if (op == '+') v + r else v - r
            }
            return v
        }

        private fun term(): Double {
            var v = power()
            while (i < s.length && (s[i] == '*' || s[i] == '/')) {
                val op = s[i++]
                val r = power()
                if (op == '/' && r == 0.0) throw IllegalArgumentException("divide by zero")
                v = if (op == '*') v * r else v / r
            }
            return v
        }

        private fun power(): Double {
            val base = unary()
            if (i < s.length && s[i] == '^') {
                i++
                return Math.pow(base, power()) // right-associative
            }
            return base
        }

        private fun unary(): Double {
            if (i < s.length && s[i] == '-') {
                i++
                return -unary()
            }
            if (i < s.length && s[i] == '+') {
                i++
                return unary()
            }
            return percent(primary())
        }

        /** "50%" is 0.5. */
        private fun percent(v: Double): Double {
            var x = v
            while (i < s.length && s[i] == '%') {
                i++
                x /= 100
            }
            return x
        }

        private fun primary(): Double {
            if (i < s.length && s[i] == '(') {
                i++
                val v = expression()
                if (i >= s.length || s[i] != ')') throw IllegalArgumentException("missing )")
                i++
                return v
            }
            val start = i
            while (i < s.length && (s[i].isDigit() || s[i] == '.')) i++
            if (start == i) throw IllegalArgumentException("number expected")
            return s.substring(start, i).toDoubleOrNull() ?: throw IllegalArgumentException("bad number")
        }
    }
}

object MathTools {
    fun all(): List<PhoneTool> = listOf(Calculate)

    private object Calculate : PhoneTool {
        override val name = "calculate"

        override fun declaration() = Schema.function(
            name,
            "Exact arithmetic. Use it for every sum, bill split, percentage or tip instead of working it out yourself. " +
                "Pass a plain expression with numbers, + - * / ^, % and brackets, e.g. \"1250*18/100\" or \"(450+320)/3\". " +
                "For \"20% of 500\" pass \"20%*500\".",
            Schema.string("expression", "The expression to calculate.", required = true),
        )

        override suspend fun run(args: JSONObject, host: ToolHost): JSONObject {
            val value = Calc.evaluate(args.text("expression"))
                ?: return Results.failed("bad_expression", "That isn't a calculation I can do exactly. Rephrase it as numbers and + - * / ^ % brackets.")
            return Results.done(Calc.show(value))
        }
    }
}
