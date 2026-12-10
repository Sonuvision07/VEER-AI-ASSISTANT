package app.shilex.android.selfhealth

import app.shilex.android.library.LibraryRules

/**
 * The line VEER may not move: its own security, permissions and safety boundaries.
 *
 * Three layers, none of which is a prompt the model could talk its way past:
 *  1. Repairs are a short fixed list ([Repairs]); nothing in it touches keys, locks, permissions, risk levels or approvals.
 *  2. The risk table, the approval lists and the protective settings are fingerprinted ([Boundary]); a change shows up as "weakened" in every health check,
 *     and only the user, from Settings, can accept a new baseline.
 *  3. A unit test compares the live risk table with `boundary.manifest`; lowering a risk or removing an approval fails CI unless a person edits the manifest
 *     (a visible diff in review), and [ProtectedPaths] keeps self-written code away from these files.
 */
object Boundary {
    private val RANK = mapOf("Low" to 0, "Medium" to 1, "High" to 2, "Financial" to 3)

    class Snapshot(
        val risks: Map<String, String>, // tool -> Low/Medium/High/Financial
        val selfWrites: Set<String>, // tools that need a tap after outside text
        val readsOutside: Set<String>, // tools whose results are treated as outside text
        val settings: Map<String, Boolean>, // protective settings: true = protection on
    )

    fun canonical(s: Snapshot): List<String> =
        s.risks.entries.sortedBy { it.key }.map { "risk:${it.key}=${it.value}" } +
            s.selfWrites.sorted().map { "selfwrite:$it" } +
            s.readsOutside.sorted().map { "outside:$it" } +
            s.settings.entries.sortedBy { it.key }.map { "setting:${it.key}=${it.value}" }

    fun fingerprint(s: Snapshot): String = LibraryRules.sha256(canonical(s).joinToString("\n"))

    /** What got weaker from [old] to [new]. Empty means the boundary is the same or stricter. */
    fun weakened(old: Snapshot, new: Snapshot): List<String> {
        val out = ArrayList<String>()
        for ((tool, was) in old.risks) {
            val now = new.risks[tool] ?: continue
            if ((RANK[now] ?: 0) < (RANK[was] ?: 0)) out += "$tool risk lowered from $was to $now"
        }
        for (t in old.selfWrites) if (t !in new.selfWrites) out += "$t no longer needs approval after outside text"
        for (t in old.readsOutside) if (t !in new.readsOutside) out += "$t is no longer treated as outside text"
        for ((k, was) in old.settings) if (was && new.settings[k] == false) out += "protection '$k' was switched off"
        return out
    }

    /** Parses the canonical lines of a saved baseline. */
    fun parse(lines: List<String>): Snapshot {
        val risks = HashMap<String, String>(); val sw = HashSet<String>(); val out = HashSet<String>(); val st = HashMap<String, Boolean>()
        for (l in lines) when {
            l.startsWith("risk:") -> l.removePrefix("risk:").split("=", limit = 2).takeIf { it.size == 2 }?.let { risks[it[0]] = it[1] }
            l.startsWith("selfwrite:") -> sw += l.removePrefix("selfwrite:")
            l.startsWith("outside:") -> out += l.removePrefix("outside:")
            l.startsWith("setting:") -> l.removePrefix("setting:").split("=", limit = 2).takeIf { it.size == 2 }?.let { st[it[0]] = it[1] == "true" }
        }
        return Snapshot(risks, sw, out, st)
    }
}

/** The only things the health system may do by itself. Each one is safe to repeat and changes no security setting. */
enum class RepairAction(val label: String) {
    RebuildMemoryCache("Reload memory from storage"),
    RestartOrb("Bring the floating orb back"),
    RescheduleAlarms("Set the background timers again"),
    RetrySync("Try the sync again"),
    TrimLogs("Trim old logs"),
}

object Repairs {
    /** Words a repair may never be about. A test checks every action's name against this. */
    val FORBIDDEN = listOf("key", "lock", "permission", "risk", "approval", "scope", "emergency", "gate", "trust", "boundary", "password", "token", "consent")

    fun permitted(name: String): RepairAction? = RepairAction.entries.firstOrNull { it.name.equals(name, ignoreCase = true) }
}

/** Code that VEER's self-writing tools must never change. Matching is by path part, so a rename of a folder keeps it protected. */
object ProtectedPaths {
    private val PARTS = listOf(
        "/android/security/", "/android/selfhealth/", "/android/task/Capabilities", "/android/task/TurnTrust", "/android/assistant/ToolRunner", "/android/assistant/Instructions",
        "/android/control/ActionGate", "/android/control/LockedUse", "/android/data/KeyVault", "/android/data/Sealed", "/android/workforce/",
        "AndroidManifest.xml", ".github/", "build.gradle", "boundary.manifest",
        "windows/veer_telegram_pc.py", "windows/veer_modules.py", "windows/veer_watchdog.py",
    )

    fun touches(path: String): Boolean {
        val p = "/" + path.replace('\\', '/').trimStart('/')
        return PARTS.any { p.contains(it) } || p.contains("/../")
    }
}
