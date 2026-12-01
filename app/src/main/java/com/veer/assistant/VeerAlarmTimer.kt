package com.veer.assistant

/** A clock request understood from the user's command. */
internal sealed interface VeerClockCommand {
    data class Timer(val seconds: Int) : VeerClockCommand
    data class Alarm(val hour: Int, val minute: Int) : VeerClockCommand

    /** The command was about a timer or alarm, but cannot be set as given. */
    data class NeedsDetail(val reply: String) : VeerClockCommand
}

/** Offline parser for timer and alarm commands. Only whole, explicit commands match. */
internal object VeerAlarmTimer {
    private const val MAX_TIMER_SECONDS = 86_400L

    private const val UNIT = "(?:seconds|second|secs|sec|minutes|minute|mins|min|hours|hour|hrs|hr|" +
        "ghante|ghanta|सेकंड|सेकेंड|मिनट|घंटे|घंटा)"
    private const val PART = "(?:\\d{1,5}|ek|एक) ?$UNIT"
    private const val DURATION = "($PART(?: (?:(?:aur|and|और) )?$PART)*)"
    private const val VERB = "(?:lagao|laga do|lagado|lagana|set karo|set kar do|chalu karo|" +
        "start karo|shuru karo|लगाओ|लगा दो|लगा दीजिए|सेट करो|चालू करो)"
    private const val TIMER = "(?:timer|टाइमर)"
    private const val ALARM = "(?:alarm|अलार्म)"

    private val timerPatterns = listOf(
        "$DURATION (?:(?:ka|ke liye|का|के लिए) )?$TIMER(?: $VERB)?",
        "(?:(?:set|start) )?(?:a )?$TIMER (?:for )?$DURATION",
        "(?:set|start) (?:a )?$DURATION $TIMER",
        "$TIMER $VERB $DURATION"
    ).map(::Regex)
    private val bareTimer = Regex("$TIMER $VERB|(?:set|start) (?:a )?$TIMER")
    private val partPattern = Regex("(\\d{1,5}|ek|एक) ?($UNIT)")

    private const val PERIOD = "(subah|dopahar|shaam|sham|raat|सुबह|दोपहर|शाम|रात)"
    // Groups: period, hour, minute, am/pm, "baje".
    private const val TIME = "(?:$PERIOD (?:ko |को )?)?(\\d{1,2})(?:[:.](\\d{2}))?" +
        "(?: ?(am|pm))?( (?:baje|बजे))?"

    private val alarmPatterns = listOf(
        "$TIME (?:(?:ka|ke liye|का|के लिए) )?$ALARM(?: $VERB)?",
        "(?:set )?(?:an )?$ALARM (?:(?:for|at) )?$TIME",
        "$ALARM $VERB $TIME",
        "$TIME $VERB $ALARM"
    ).map(::Regex)
    private val bareAlarm = Regex("$ALARM $VERB|set (?:an )?$ALARM")

    fun parse(command: String): VeerClockCommand? {
        var text = command.trim().lowercase(java.util.Locale.ROOT)
            .replace("a.m.", "am").replace("p.m.", "pm")
            .replace(Regex("[?!,।]+"), " ")
            .replace(Regex("\\s+"), " ")
            .trim().trimEnd('.').trim()
        if (text.isEmpty() || text.length > 80) return null
        listOf("hey veer ", "veer ", "please ").forEach { text = text.removePrefix(it) }

        if (bareTimer.matches(text)) {
            return VeerClockCommand.NeedsDetail("Boss, kitni der ka timer? Jaise: 10 minute ka timer lagao")
        }
        timerPatterns.firstNotNullOfOrNull { it.matchEntire(text) }?.let { return timer(it.groupValues[1]) }

        val tomorrow = text.startsWith("kal ") || text.startsWith("कल ")
        if (tomorrow) text = text.substringAfter(' ')
        if (bareAlarm.matches(text)) {
            return VeerClockCommand.NeedsDetail("Boss, kitne baje ka alarm? Jaise: subah 7 baje alarm lagao")
        }
        val match = alarmPatterns.firstNotNullOfOrNull { it.matchEntire(text) } ?: return null
        if (tomorrow) {
            return VeerClockCommand.NeedsDetail(
                "Boss, abhi tareekh wala alarm nahi lagta. \"kal\" hata kar time boliye; " +
                    "alarm agli baar wo time aane par bajega."
            )
        }
        return alarm(match.groupValues)
    }

    private fun timer(duration: String): VeerClockCommand {
        val seconds = partPattern.findAll(duration).sumOf { part ->
            val count = part.groupValues[1].toLongOrNull() ?: 1L
            val unit = part.groupValues[2]
            count * when {
                unit.startsWith("s") || unit.startsWith("से") -> 1L
                unit.startsWith("m") || unit == "मिनट" -> 60L
                else -> 3_600L
            }
        }
        return if (seconds in 1..MAX_TIMER_SECONDS) {
            VeerClockCommand.Timer(seconds.toInt())
        } else {
            VeerClockCommand.NeedsDetail("Boss, timer 1 second se 24 ghante tak ka ho sakta hai.")
        }
    }

    private fun alarm(groups: List<String>): VeerClockCommand? {
        val period = groups[1]
        val hour = groups[2].toInt()
        val minute = groups[3].ifEmpty { "0" }.toInt()
        val meridiem = groups[4]
        // A bare number such as "alarm 5" is too unclear to treat as a time.
        if (period.isEmpty() && meridiem.isEmpty() && groups[3].isEmpty() && groups[5].isEmpty()) return null
        val invalid = VeerClockCommand.NeedsDetail(
            "Boss, ye time samajh nahi aaya. Jaise: shaam 6:30 baje alarm lagao"
        )
        if (hour > 23 || minute > 59) return invalid

        if (period.isEmpty() && meridiem.isEmpty()) {
            return if (hour in 1..12) {
                VeerClockCommand.NeedsDetail(
                    "Boss, subah ya shaam? Poora boliye, jaise: subah $hour baje alarm lagao"
                )
            } else VeerClockCommand.Alarm(hour, minute)
        }
        val fromMeridiem = meridiem.takeIf { it.isNotEmpty() }?.let {
            if (hour in 1..12) hour % 12 + (if (it == "pm") 12 else 0) else return invalid
        }
        val fromPeriod = period.takeIf { it.isNotEmpty() }?.let {
            // With am/pm also given, the two must agree.
            if (fromMeridiem != null) {
                if (fromMeridiem in hoursFor(it)) fromMeridiem else return invalid
            } else {
                hoursFor(it).firstOrNull { candidate -> candidate == hour || candidate % 12 == hour % 12 && hour <= 12 }
                    ?: return invalid
            }
        }
        return VeerClockCommand.Alarm(fromPeriod ?: fromMeridiem ?: return invalid, minute)
    }

    /** The 24-hour clock hours each spoken part of the day can mean. */
    private fun hoursFor(period: String): List<Int> = when (period) {
        "subah", "सुबह" -> (3..11).toList()
        "dopahar", "दोपहर" -> (11..16).toList()
        "shaam", "sham", "शाम" -> (15..21).toList()
        else -> (19..23) + (0..4)
    }

    fun describe(command: VeerClockCommand): String = when (command) {
        is VeerClockCommand.Timer -> {
            val hours = command.seconds / 3_600
            val minutes = command.seconds % 3_600 / 60
            val seconds = command.seconds % 60
            listOfNotNull(
                hours.takeIf { it > 0 }?.let { "$it ghante" },
                minutes.takeIf { it > 0 }?.let { "$it minute" },
                seconds.takeIf { it > 0 }?.let { "$it second" }
            ).joinToString(" ") + " ka timer"
        }
        is VeerClockCommand.Alarm -> {
            val hour = (command.hour % 12).let { if (it == 0) 12 else it }
            val minute = command.minute.toString().padStart(2, '0')
            "$hour:$minute ${if (command.hour < 12) "AM" else "PM"} ka alarm"
        }
        is VeerClockCommand.NeedsDetail -> command.reply
    }
}
