package app.shilex.android.security

import java.time.LocalDate

/** One installed app and the sensitive things it can do. */
data class AppAccess(val name: String, val sideloaded: Boolean, val granted: Set<String>)

/** Turns the phone's settings and app permissions into a short, honest report. Pure and unit-tested. */
object SecurityReport {
    const val SMS = "SMS"
    const val CALLS = "call history"
    const val CONTACTS = "contacts"
    const val MIC = "microphone"
    const val CAMERA = "camera"
    const val LOCATION = "location"
    const val OVERLAY = "draw over other apps"
    const val INSTALL = "install other apps"

    private val HEAVY = setOf(SMS, CALLS)

    class Settings(
        val lockSet: Boolean,
        val usbDebugging: Boolean,
        val patch: LocalDate?,
        val accessibility: List<String>,
        val apps: List<AppAccess>,
        val today: LocalDate,
    )

    /** Apps worth a look: sideloaded with heavy access, or holding several sensitive permissions. */
    fun watch(apps: List<AppAccess>): List<AppAccess> = apps.filter { a ->
        val heavy = a.granted.count { it in HEAVY }
        (a.sideloaded && a.granted.isNotEmpty() && (heavy > 0 || a.granted.size >= 3)) || heavy >= 2 || a.granted.size >= 5
    }.sortedByDescending { it.granted.size + if (it.sideloaded) 3 else 0 }

    fun build(s: Settings): String = buildString {
        val problems = mutableListOf<String>()
        if (!s.lockSet) problems += "No screen lock is set. Anyone who picks up the phone can open everything. Set a PIN, pattern or fingerprint."
        if (s.usbDebugging) problems += "USB debugging is on. Turn it off in Developer options unless you need it."
        val age = s.patch?.let { java.time.temporal.ChronoUnit.DAYS.between(it, s.today) }
        if (age != null && age > 270) problems += "The security update on this phone is from ${s.patch} (over ${age / 30} months old). Check Settings → System update."
        if (s.accessibility.isNotEmpty()) {
            problems += "These apps can read and control your screen (accessibility): ${s.accessibility.joinToString()}. Keep only the ones you trust."
        }
        val risky = watch(s.apps)
        if (risky.isNotEmpty()) {
            problems += "Apps to look at (permissions allowed): " + risky.take(5).joinToString("; ") { a ->
                a.name + (if (a.sideloaded) " (not from Play Store)" else "") + " - " + a.granted.sorted().joinToString()
            } + ". Open Settings → Apps → the app → Permissions to remove what it doesn't need."
        }
        if (problems.isEmpty()) {
            append("Nothing worrying found in the lock, update, accessibility and app permissions I can see.")
        } else {
            append(problems.size).append(if (problems.size == 1) " thing to fix:" else " things to look at:")
            problems.forEach { append("\n- ").append(it) }
        }
        append("\nI only see apps with an icon, so a hidden app would not show here. This is a check-up, not an antivirus.")
    }
}
