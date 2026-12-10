package app.shilex.android.selfhealth

import android.Manifest
import android.app.ActivityManager
import android.app.AlarmManager
import android.app.ApplicationExitInfo
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import android.os.StatFs
import android.provider.Settings as AndroidSettings
import androidx.core.content.ContextCompat
import app.shilex.android.BuildConfig
import app.shilex.android.DiagFile
import app.shilex.android.brain.local.BrainConfig
import app.shilex.android.brain.local.LocalBrain
import app.shilex.android.control.ControlService
import app.shilex.android.data.KeyVault
import app.shilex.android.data.Sealed
import app.shilex.android.data.SealedPrefs
import app.shilex.android.data.Settings
import app.shilex.android.health.HealthRules
import app.shilex.android.health.MistakeLog
import app.shilex.android.library.LibraryStore
import app.shilex.android.memory.MemoryRules
import app.shilex.android.memory.MemoryStore
import app.shilex.android.orb.FloatingOrb
import app.shilex.android.sync.SyncRunner
import app.shilex.android.task.Capabilities
import app.shilex.android.task.TurnTrust
import java.io.File

/** The phone's doctor. Everything in [quick] works with no internet; [deep] also looks at the servers. Never throws, never changes a setting. */
object HealthRunner {
    private fun safe(area: String, name: String, block: () -> List<Check>): List<Check> =
        try { block() } catch (e: Exception) { listOf(Check(area, name, Level.Skip, "could not be checked (${e.javaClass.simpleName})")) }

    fun quick(context: Context): HealthReport {
        val now = System.currentTimeMillis()
        return HealthReport(
            safe("phone", "basics") { basics(context) } + safe("memory", "memory") { memory(context) } + safe("storage", "storage") { storage(context) } +
                safe("crash", "crashes") { crashes(context) } + safe("service", "services") { services(context) } +
                safe("boundary", "safety boundary") { boundary(context) } + safe("backup", "backup") { backup(context) } +
                safe("update", "update") { updateState(context) } + safe("errors", "errors") { errors(context) },
            now,
        )
    }

    fun deep(context: Context): HealthReport {
        val q = quick(context)
        return HealthReport(q.checks + safe("server", "servers") { servers(context) } + safe("regression", "regression") { regression(context) } + safe("backup", "cloud backup") { cloudBackup(context) }, q.at)
    }

    // ---- the checks

    private fun basics(c: Context): List<Check> {
        val out = ArrayList<Check>()
        val vault = KeyVault(c)
        out += if (vault.read(KeyVault.GEMINI_KEY) != null) Check("phone", "Gemini key", Level.Ok, "set") else Check("phone", "Gemini key", Level.Warn, "missing", "Add it in Settings; most features need it.")
        val mic = ContextCompat.checkSelfPermission(c, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        out += if (mic) Check("phone", "microphone", Level.Ok, "allowed") else Check("phone", "microphone", Level.Warn, "permission off", "Allow it in the phone's app settings (VEER cannot do this itself).")
        out += if (c.getSystemService(NotificationManager::class.java).areNotificationsEnabled()) Check("phone", "notifications", Level.Ok, "on") else Check("phone", "notifications", Level.Warn, "off", "Turn them on in the phone's app settings.")
        out += if (c.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(c.packageName)) Check("phone", "battery", Level.Ok, "unrestricted") else Check("phone", "battery", Level.Warn, "battery saver may stop the wake word", "Set Battery to Unrestricted for VEER.")
        return out
    }

    private fun memory(c: Context): List<Check> {
        val prefs = SealedPrefs(c, "memory")
        val rawPrefs = c.getSharedPreferences("memory", Context.MODE_PRIVATE)
        fun raw(key: String): MemoryDiag.Raw {
            val stored = rawPrefs.getString(key, null)
            if (stored.isNullOrBlank()) return MemoryDiag.Raw(false, null)
            return MemoryDiag.Raw(true, prefs.getString(key, null))
        }
        val out = ArrayList<Check>()
        out += MemoryDiag.inspect("notes", raw("notes"), "t", MemoryRules.MAX_NOTES)
        out += MemoryDiag.inspect("knowledge", raw("knowledge"), "t", MemoryRules.MAX_KNOWLEDGE)
        out += MemoryDiag.inspectRoutines(raw("routines"))
        // Reading through the app's own store must agree with the raw text.
        runCatching { MemoryStore.invalidate(); MemoryStore(c).notes().size }.onFailure { out += Check("memory", "memory store", Level.Fail, "reading notes crashed (${it.javaClass.simpleName})", "Restore from a backup.") }
        return out
    }

    private fun storage(c: Context): List<Check> {
        val stat = StatFs(c.filesDir.path)
        val freeMb = stat.availableBytes / 1_000_000
        val lib = File(c.filesDir, "library").walkTopDown().filter { it.isFile }.sumOf { it.length() } / 1_000_000
        val diag = File(c.filesDir, DiagFile.NAME).takeIf { it.exists() }?.length()?.div(1000) ?: 0
        return listOf(
            when {
                freeMb < 50 -> Check("storage", "free space", Level.Fail, "only $freeMb MB left", "Free some storage: saves and backups will start to fail.")
                freeMb < 300 -> Check("storage", "free space", Level.Warn, "$freeMb MB left", "Free some storage soon.")
                else -> Check("storage", "free space", Level.Ok, "$freeMb MB free (library $lib MB, log $diag KB)")
            },
        )
    }

    private fun crashes(c: Context): List<Check> {
        val out = ArrayList<Check>()
        val saved = File(c.filesDir, "crash.txt").exists()
        out += if (saved) Check("crash", "last crash", Level.Warn, "a crash report from the last run is saved", "It is sent to your Telegram only if you turned that on; otherwise it stays here.") else Check("crash", "last crash", Level.Ok, "none saved")
        if (SafeStart.inSafeMode(c)) out += Check("crash", "safe mode", Level.Fail, "the app crashed several times in a row, so optional background work (sync, auto start) is paused", "Update the app; the optional work resumes after a start that doesn't crash.")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val reasons = c.getSystemService(ActivityManager::class.java).getHistoricalProcessExitReasons(c.packageName, 0, 20)
                .filter { System.currentTimeMillis() - it.timestamp < 7 * 86_400_000L }
            val crash = reasons.count { it.reason == ApplicationExitInfo.REASON_CRASH || it.reason == ApplicationExitInfo.REASON_CRASH_NATIVE }
            val anr = reasons.count { it.reason == ApplicationExitInfo.REASON_ANR }
            val mem = reasons.count { it.reason == ApplicationExitInfo.REASON_LOW_MEMORY }
            val killed = reasons.count { it.reason == ApplicationExitInfo.REASON_USER_REQUESTED || it.reason == ApplicationExitInfo.REASON_OTHER }
            out += when {
                crash + anr >= 3 -> Check("crash", "last 7 days", Level.Fail, "$crash crashes and $anr freezes (ANR)", "Run the deep check and send the crash report; update the app.")
                crash + anr > 0 || mem > 0 -> Check("crash", "last 7 days", Level.Warn, "$crash crashes, $anr freezes, $mem killed for low memory")
                else -> Check("crash", "last 7 days", Level.Ok, "no crashes or freezes recorded by Android" + if (killed > 0) " ($killed normal stops)" else "")
            }
        } else out += Check("crash", "exit history", Level.Skip, "needs Android 11 or newer")
        return out
    }

    private fun services(c: Context): List<Check> {
        val out = ArrayList<Check>()
        val enabled = AndroidSettings.Secure.getString(c.contentResolver, AndroidSettings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
        val me = ComponentName(c, ControlService::class.java).flattenToString()
        out += if (enabled.contains(me)) Check("service", "phone control service", Level.Ok, "on") else Check("service", "phone control service", Level.Skip, "off (optional)", "Turn it on in Accessibility settings if you want hands-free phone control; only you can do this.")
        out += if (FloatingOrb.allowed(c)) Check("service", "floating orb", Level.Ok, "allowed to draw over apps") else Check("service", "floating orb", Level.Skip, "overlay permission off (optional)")
        return out
    }

    private fun boundary(c: Context): List<Check> {
        val s = snapshot(c)
        val store = BoundaryStore(c)
        val base = store.baseline()
        if (base == null) { store.setBaseline(s); return listOf(Check("boundary", "safety boundary", Level.Ok, "baseline saved (${Boundary.fingerprint(s).take(8)}); future weakening will be reported")) }
        val weak = Boundary.weakened(base, s)
        val same = Boundary.fingerprint(base) == Boundary.fingerprint(s)
        return when {
            weak.isNotEmpty() -> listOf(Check("boundary", "safety boundary", Level.Fail, "WEAKER than the baseline: " + weak.take(5).joinToString("; "), "If you did this on purpose, accept it in Settings, Health. VEER cannot accept it for you."))
            !same -> listOf(Check("boundary", "safety boundary", Level.Ok, "stricter or extended since the baseline (new tools or protections); accept in Settings to update the baseline"))
            else -> listOf(Check("boundary", "safety boundary", Level.Ok, "unchanged (${Boundary.fingerprint(s).take(8)})"))
        }
    }

    fun snapshot(c: Context): Boundary.Snapshot = Boundary.Snapshot(
        Capabilities.tools.associateWith { Capabilities.of(it)!!.risk.name },
        TurnTrust.SELF_WRITES, TurnTrust.READS_OUTSIDE_TEXT,
        mapOf("app_lock" to Settings(c).appLock),
    )

    private fun backup(c: Context): List<Check> {
        val snap = SnapshotStore(c)
        return listOf(
            when (val r = snap.verify()) {
                null -> Check("backup", "pre-update snapshot", Level.Skip, "none yet (one is taken before each update)")
                else -> if (r >= 0) Check("backup", "pre-update snapshot", Level.Ok, "readable, $r groups of data") else Check("backup", "pre-update snapshot", Level.Fail, "exists but cannot be read", "Make a new backup in Settings.")
            },
        )
    }

    private fun updateState(c: Context): List<Check> {
        val s = SafeUpdate.last(c) ?: return listOf(Check("update", "last update", Level.Ok, "build ${BuildConfig.VERSION_CODE}, no update check recorded yet"))
        return listOf(
            if (s.state == UpdateVerdict.State.Unhealthy) Check("update", "last update", Level.Fail, "build ${s.build} did not pass its checks: ${s.detail}", "Restore the pre-update data from Settings, Health, and install the previous build from the releases page.")
            else Check("update", "last update", Level.Ok, "build ${s.build} passed its checks (${s.detail})"),
        )
    }

    private fun errors(c: Context): List<Check> {
        val stats = MistakeLog.load(c.filesDir)
        val log = runCatching { File(c.filesDir, DiagFile.NAME).takeIf { it.exists() }?.readText().orEmpty() }.getOrDefault("")
        val r = ErrorAnalysis.analyse(stats, HealthRules.warnings(log, 60), System.currentTimeMillis())
        return if (r.tools.none { it.recent && it.rate >= 50 }) listOf(Check("errors", "repeating errors", Level.Ok, if (r.tools.isEmpty()) "none" else "${r.tools.size} tools with old failures; run the error analysis"))
        else listOf(Check("errors", "repeating errors", Level.Warn, r.tools.filter { it.recent && it.rate >= 50 }.take(3).joinToString("; ") { "${it.tool} fails ${it.rate}%" }, "Ask for the error analysis to see causes and fixes."))
    }

    // ---- deep checks (network)

    private fun servers(c: Context): List<Check> {
        val v = KeyVault(c)
        val out = ArrayList<Check>()
        if (LocalBrain.configured(v)) {
            val client = LocalBrain.client(v)!!
            val t0 = System.nanoTime()
            val result = runCatching { client.models() }
            val ms = (System.nanoTime() - t0) / 1_000_000
            out += ServerRules.evaluate("home AI server", ms, result.exceptionOrNull()?.message ?: result.exceptionOrNull()?.javaClass?.simpleName, result.getOrDefault(emptyList()),
                listOf(BrainConfig.fastModel(v), BrainConfig.reasonModel(v)).distinct())
        } else out += Check("server", "home AI server", Level.Skip, "not set up (optional)")
        if (SyncRunner.configured(v)) {
            val t0 = System.nanoTime()
            val r = runCatching { SyncRunner.transport(v).call("GET", "/health", null) }
            out += ServerRules.evaluate("sync server", (System.nanoTime() - t0) / 1_000_000, r.exceptionOrNull()?.message ?: r.exceptionOrNull()?.javaClass?.simpleName, emptyList(), emptyList())
        } else out += Check("server", "sync server", Level.Skip, "not set up (optional)")
        return out
    }

    private fun cloudBackup(c: Context): List<Check> = listOf(Check("backup", "cloud backup", Level.Skip, "checked on request: backup_verify"))

    private fun regression(c: Context): List<Check> {
        val r = Regression.run(RegressionCases.pure() + RegressionCases.device(c))
        return listOf(if (r.failed.isEmpty()) Check("regression", "regression check", Level.Ok, "${r.passed.size} cases passed") else Check("regression", "regression check", Level.Fail, "failed: ${r.failed.joinToString()}", "Update the app; if it just updated, restore the pre-update data and report it."))
    }

    fun regressionText(c: Context): String = Regression.run(RegressionCases.pure() + RegressionCases.device(c)).text()

    fun errorText(c: Context): String {
        val stats = MistakeLog.load(c.filesDir)
        val log = runCatching { File(c.filesDir, DiagFile.NAME).takeIf { it.exists() }?.readText().orEmpty() }.getOrDefault("")
        return ErrorAnalysis.text(ErrorAnalysis.analyse(stats, HealthRules.warnings(log, 60), System.currentTimeMillis()))
    }

    /** Only the actions in [RepairAction]. Nothing here touches a key, lock, permission, risk level or approval. */
    fun repair(c: Context): String {
        val done = ArrayList<String>()
        for (a in RepairAction.entries) {
            val r = runCatching {
                when (a) {
                    RepairAction.RebuildMemoryCache -> MemoryStore.invalidate()
                    RepairAction.RestartOrb -> FloatingOrb.sync(c)
                    RepairAction.RescheduleAlarms -> app.shilex.android.update.Updater.scheduleBackground(c)
                    RepairAction.RetrySync -> if (SyncRunner.configured(KeyVault(c))) SyncRunner.syncNow(c)
                    RepairAction.TrimLogs -> File(c.filesDir, DiagFile.NAME).takeIf { it.exists() && it.length() > 2_000_000 }?.delete()
                }
            }
            done += (if (r.isSuccess) "✓ " else "✗ ") + a.label
        }
        app.shilex.android.security.AuditLog.event(c, "health_repair")
        return "Repairs run (nothing about security, permissions or keys is ever touched):\n" + done.joinToString("\n")
    }
}

/** The saved baseline of the safety boundary. Only the Settings screen may replace it. */
class BoundaryStore(context: Context) {
    private val prefs = SealedPrefs(context.applicationContext, "boundary")

    fun baseline(): Boundary.Snapshot? = prefs.getString("lines", null)?.split("\n")?.let { Boundary.parse(it) }

    fun setBaseline(s: Boundary.Snapshot) { prefs.edit().putString("lines", Boundary.canonical(s).joinToString("\n")).apply() }
}
