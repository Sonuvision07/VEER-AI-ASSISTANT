package app.shilex.android.skills

import java.util.Locale

/**
 * A small, safe calculator for skills: numbers, the input names, + - * / % ^, brackets and a few functions.
 * It can't reach the phone, the network or files, and it always ends (length and depth are limited).
 */
object SkillMath {
    class MathError(message: String) : Exception(message)

    const val MAX_LEN = 300
    private const val MAX_DEPTH = 30
    val FUNCTIONS = setOf("round", "min", "max", "abs", "sqrt", "floor", "ceil", "pow")

    fun eval(expr: String, vars: Map<String, Double>): Double = Parser(expr, vars, lenient = false).run()

    /** Whether [expr] is well formed for these input names (a problem text) or null. Division by zero is ignored here. */
    fun check(expr: String, names: Set<String>): String? = try {
        Parser(expr, names.associateWith { 1.0 }, lenient = true).run()
        null
    } catch (e: MathError) {
        e.message
    }

    fun format(v: Double, fmt: String): String {
        fun plain(x: Double): String {
            val s = String.format(Locale.US, "%.2f", x)
            return if (s.contains('.')) s.trimEnd('0').trimEnd('.') else s
        }
        return when {
            fmt == "inr" && Math.abs(v) < 1e12 -> {
                val paise = Math.round(Math.abs(v) * 100)
                (if (v < 0 && paise != 0L) "-" else "") + app.shilex.android.money.Ledger.money(paise)
            }
            fmt == "pct" -> plain(v) + "%"
            else -> plain(v)
        }
    }

    private class Parser(private val text: String, private val vars: Map<String, Double>, private val lenient: Boolean) {
        private var i = 0
        private var depth = 0

        fun run(): Double {
            if (text.isBlank()) throw MathError("Empty formula")
            if (text.length > MAX_LEN) throw MathError("Formula is too long")
            val v = expr()
            skip()
            if (i < text.length) throw MathError("Unexpected '${text[i]}'")
            return v
        }

        private fun skip() { while (i < text.length && text[i].isWhitespace()) i++ }

        private fun peek(): Char { skip(); return if (i < text.length) text[i] else '\u0000' }

        private fun ok(v: Double): Double = if (v.isNaN() || v.isInfinite() || Math.abs(v) > 1e300) throw MathError("The result is too large or not a number") else v

        private fun expr(): Double {
            var v = term()
            while (true) {
                when (peek()) {
                    '+' -> { i++; v = ok(v + term()) }
                    '-' -> { i++; v = ok(v - term()) }
                    else -> return v
                }
            }
        }

        private fun term(): Double {
            var v = unary()
            while (true) {
                when (peek()) {
                    '*' -> { i++; v = ok(v * unary()) }
                    '/' -> { i++; val d = unary(); v = ok(v / divisor(d)) }
                    '%' -> { i++; val d = unary(); v = ok(v % divisor(d)) }
                    else -> return v
                }
            }
        }

        private fun divisor(d: Double): Double = if (Math.abs(d) < 1e-12) { if (lenient) 1.0 else throw MathError("Division by zero") } else d

        private fun unary(): Double {
            if (++depth > MAX_DEPTH) throw MathError("Formula is too deeply nested")
            try {
                if (peek() == '-') { i++; return -unary() }
                if (peek() == '+') { i++; return unary() }
                val base = atom()
                if (peek() == '^') { i++; return ok(Math.pow(base, unary())) }
                return base
            } finally {
                depth--
            }
        }

        private fun atom(): Double {
            val c = peek()
            if (c == '(') {
                i++
                val v = expr()
                if (peek() != ')') throw MathError("Missing )")
                i++
                return v
            }
            if (c.isDigit() || c == '.') {
                val start = i
                while (i < text.length && (text[i].isDigit() || text[i] == '.')) i++
                return text.substring(start, i).toDoubleOrNull() ?: throw MathError("Bad number '${text.substring(start, i)}'")
            }
            if (c.isLetter() || c == '_') {
                val start = i
                while (i < text.length && (text[i].isLetterOrDigit() || text[i] == '_')) i++
                val name = text.substring(start, i)
                if (peek() == '(') {
                    i++
                    val args = mutableListOf<Double>()
                    if (peek() != ')') {
                        args += expr()
                        while (peek() == ',') { i++; args += expr() }
                    }
                    if (peek() != ')') throw MathError("Missing ) after $name")
                    i++
                    return call(name, args)
                }
                return vars[name] ?: throw MathError("Unknown name '$name'")
            }
            throw MathError(if (c == '\u0000') "The formula ends too early" else "Unexpected '$c'")
        }

        private fun call(name: String, a: List<Double>): Double {
            fun need(n: Int) { if (a.size != n) throw MathError("$name needs $n value(s)") }
            return when (name) {
                "abs" -> { need(1); Math.abs(a[0]) }
                "floor" -> { need(1); Math.floor(a[0]) }
                "ceil" -> { need(1); Math.ceil(a[0]) }
                "sqrt" -> { need(1); if (a[0] < 0) throw MathError("sqrt of a negative number"); Math.sqrt(a[0]) }
                "pow" -> { need(2); ok(Math.pow(a[0], a[1])) }
                "min" -> { if (a.size < 2) throw MathError("min needs 2 or more values"); a.min() }
                "max" -> { if (a.size < 2) throw MathError("max needs 2 or more values"); a.max() }
                "round" -> {
                    if (a.size !in 1..2) throw MathError("round needs 1 or 2 values")
                    val digits = (if (a.size == 2) a[1] else 0.0).toInt().coerceIn(0, 8)
                    val p = Math.pow(10.0, digits.toDouble())
                    if (Math.abs(a[0] * p) > 1e15) a[0] else Math.round(a[0] * p) / p
                }
                else -> throw MathError("Unknown function '$name'")
            }
        }
    }
}
