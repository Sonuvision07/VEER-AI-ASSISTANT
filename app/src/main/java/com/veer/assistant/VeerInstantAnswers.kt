package com.veer.assistant

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Answers time, date and arithmetic questions on the phone, without network or API key.
 * Matching is deliberately strict: anything else returns null and goes to the AI.
 */
internal object VeerInstantAnswers {
    private const val MAX_COMMAND_CHARS = 100
    private val math = MathContext(20, RoundingMode.HALF_UP)

    private val timeQuestions = setOf(
        "time", "time kya hai", "time kya hua hai", "time kya ho raha hai", "abhi time kya hai",
        "abhi time kya hua hai", "kitne baje hain", "kitne baje hai", "kitna baja hai",
        "abhi kitne baje hain", "abhi kitne baje hai", "what time is it", "what is the time",
        "what's the time", "समय क्या हुआ है", "टाइम क्या हुआ है", "टाइम क्या है",
        "कितने बजे हैं", "कितने बजे है", "अभी कितने बजे हैं"
    )
    private val dateQuestions = setOf(
        "date", "aaj ki date", "aaj ki date kya hai", "aaj kya date hai", "aaj ki tarikh",
        "aaj ki tarikh kya hai", "aaj kya tarikh hai", "today's date", "what is the date",
        "what is today's date", "what's the date", "आज की तारीख", "आज की तारीख क्या है",
        "आज क्या तारीख है", "आज की डेट क्या है"
    )
    private val dayQuestions = setOf(
        "aaj kaun sa din hai", "aaj konsa din hai", "aaj kaunsa din hai", "aaj kya din hai",
        "what day is it", "what day is today", "आज कौन सा दिन है", "आज क्या दिन है"
    )

    private val wakePrefixes = listOf("hey veer ", "veer ", "please ")
    private val calculationPrefixes = listOf("calculate ", "what is ", "what's ", "hisab karo ")
    private val calculationSuffixes = listOf(
        " kitna hota hai", " kitna hoga", " kitna hai", " kitne hote hain", " कितना होता है",
        " कितना होगा", " कितना है", " calculate karo", " ="
    )
    private val operatorWords = listOf(
        "multiplied by" to "*", "divided by" to "/", "plus" to "+", "minus" to "-",
        "into" to "*", "times" to "*", "guna" to "*", "प्लस" to "+", "माइनस" to "-",
        "गुणा" to "*", "×" to "*", "÷" to "/", "−" to "-"
    )

    fun answer(command: String, now: LocalDateTime = LocalDateTime.now()): String? {
        var text = command.trim().lowercase(Locale.ROOT)
            .replace('’', '\'')
            .replace(Regex("[?!।]+"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .removeSuffix(".")
            .trim()
        if (text.isEmpty() || text.length > MAX_COMMAND_CHARS) return null
        wakePrefixes.forEach { text = text.removePrefix(it).trim() }

        return when (text) {
            in timeQuestions -> "Boss, abhi ${format(now, "h:mm a")} ho rahe hain."
            in dateQuestions -> "Boss, aaj ${format(now, "d MMMM yyyy")} hai."
            in dayQuestions -> "Boss, aaj ${format(now, "EEEE")} hai."
            else -> calculate(text)
        }
    }

    private fun format(now: LocalDateTime, pattern: String): String =
        now.format(DateTimeFormatter.ofPattern(pattern, Locale.ENGLISH))

    private fun calculate(input: String): String? {
        var text = input
        var asked = false
        calculationPrefixes.firstOrNull { text.startsWith(it) }?.let {
            text = text.removePrefix(it).trim()
            asked = true
        }
        calculationSuffixes.firstOrNull { text.endsWith(it) }?.let {
            text = text.removeSuffix(it).trim()
            asked = true
        }
        // Thousands separators, including Indian grouping such as 1,00,000.
        text = text.replace(Regex("(?<=\\d),(?=\\d)"), "")
        percentage(text)?.let { return it }

        // "24/7", "2-3" or a date typed on its own is not a calculation request.
        if (!asked && text.matches(Regex("\\d+([-/]\\d+)+"))) return null

        operatorWords.forEach { (word, symbol) -> text = text.replace(word, " $symbol ") }
        text = text.replace(Regex("(?<=[\\d)])\\s*x\\s*(?=[\\d(])"), "*")
        if (!text.matches(Regex("[0-9+\\-*/(). ]+"))) return null
        // Require a real operation between two values, so a lone number goes to the AI.
        if (!Regex("[\\d)]\\s*[+\\-*/]\\s*[-(]*\\s*[\\d.]").containsMatchIn(text)) return null

        return try {
            "Boss, jawab hai ${plain(Parser(text.replace(" ", ""), text).parse())}."
        } catch (_: DivisionByZero) {
            "Boss, zero se divide nahi kar sakte."
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    private fun percentage(text: String): String? {
        val number = "(\\d+(?:\\.\\d+)?)"
        val percent = "\\s*(?:%|percent|प्रतिशत)"
        val english = Regex("$number$percent of $number").matchEntire(text)
        val hindi = Regex("$number (?:ka|का) $number$percent").matchEntire(text)
        val (rate, base) = when {
            english != null -> english.groupValues[1] to english.groupValues[2]
            hindi != null -> hindi.groupValues[2] to hindi.groupValues[1]
            else -> return null
        }
        val result = BigDecimal(base).multiply(BigDecimal(rate), math)
            .divide(BigDecimal(100), math)
        return "Boss, $base ka $rate% = ${plain(result)}."
    }

    private fun plain(value: BigDecimal): String {
        val rounded = if (value.scale() > 8) value.setScale(8, RoundingMode.HALF_UP) else value
        return if (rounded.signum() == 0) "0" else rounded.stripTrailingZeros().toPlainString()
    }

    private class DivisionByZero : RuntimeException()

    /** Small recursive-descent parser with normal operator precedence. */
    private class Parser(private val source: String, spaced: String) {
        private var position = 0

        init {
            // Do not silently join separate numbers such as "12 34 + 1".
            require(!Regex("[\\d.]\\s+[\\d.]").containsMatchIn(spaced))
        }

        fun parse(): BigDecimal {
            val value = sum()
            require(position == source.length)
            return value
        }

        private fun sum(): BigDecimal {
            var value = product()
            while (true) {
                value = when {
                    take('+') -> value.add(product(), math)
                    take('-') -> value.subtract(product(), math)
                    else -> return value
                }
            }
        }

        private fun product(): BigDecimal {
            var value = factor()
            while (true) {
                value = when {
                    take('*') -> value.multiply(factor(), math)
                    take('/') -> {
                        val divisor = factor()
                        if (divisor.signum() == 0) throw DivisionByZero()
                        value.divide(divisor, math)
                    }
                    else -> return value
                }
            }
        }

        private fun factor(): BigDecimal {
            if (take('-')) return factor().negate()
            if (take('(')) {
                val value = sum()
                require(take(')'))
                return value
            }
            val start = position
            while (position < source.length && (source[position].isDigit() || source[position] == '.')) {
                position++
            }
            // NumberFormatException is an IllegalArgumentException.
            return BigDecimal(source.substring(start, position))
        }

        private fun take(expected: Char): Boolean {
            if (position >= source.length || source[position] != expected) return false
            position++
            return true
        }
    }
}
