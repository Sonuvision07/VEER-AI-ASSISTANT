package app.shilex.android.selfhealth

import android.content.Context
import app.shilex.android.BuildConfig
import app.shilex.android.Diag
import app.shilex.android.data.Sealed
import app.shilex.android.health.Backup
import app.shilex.android.memory.MemoryStore
import app.shilex.android.security.AuditLog
import org.json.JSONObject
import java.io.File

/** A copy of the personal data taken before an update, encrypted with this phone's key, so a bad update can be rolled back (data only). */
class SnapshotStore(private val context: Context) {
    private val dir get() = File(context.filesDir, "snapshots")
    private val file get() = File(dir, "pre-update.bin")

    fun take(build: Int): Boolean = runCatching {
        dir.mkdirs()
        val tmp = File(dir, "pre-update.tmp")
        tmp.writeText(Sealed.writeFile(context, JSONObject().put("build", build).put("at", System.currentTimeMillis()).put("data", Backup.plainJson(context)).toString()))
        tmp.renameTo(file)
    }.getOrDefault(false)

    private fun read(): JSONObject? = runCatching { Sealed.readFile(context, file.readText())?.let { JSONObject(it) } }.getOrNull()

    /** null: no snapshot. -1: there is one but it can't be read. Otherwise the number of data groups inside. */
    fun verify(): Int? {
        if (!file.exists()) return null
        val j = read() ?: return -1
        return Backup.fromJson(j.optString("data"))?.size ?: -1
    }

    fun build(): Int? = read()?.optInt("build")

    /** Puts the snapshot's data back. Only the Settings button calls this. Returns the number of groups, or null. */
    fun restore(): Int? {
        val j = read() ?: return null
        val files = Backup.fromJson(j.optString("data")) ?: return null
        val n = Backup.applyFiles(context, files)
        MemoryStore.invalidate()
        AuditLog.event(context, "snapshot_restored")
        return n
    }
}

/** Before an update: take a snapshot. After the first start of a new build: run the checks and record whether it is healthy. */
object SafeUpdate {
    class Last(val build: Int, val state: UpdateVerdict.State, val detail: String, val at: Long)

    private fun prefs(c: Context) = c.getSharedPreferences("safe_update", Context.MODE_PRIVATE)

    fun beforeInstall(c: Context) {
        val ok = SnapshotStore(c).take(BuildConfig.VERSION_CODE)
        AuditLog.event(c, if (ok) "update_snapshot_taken" else "update_snapshot_failed")
        Diag.i("update: data snapshot ${if (ok) "taken" else "FAILED"} before install")
    }

    /** Blocking; call from a thread. Safe to call on every start: it does something only when the build changed. */
    fun afterStart(c: Context) {
        val p = prefs(c)
        val previous = p.getInt("last_build", 0)
        val now = BuildConfig.VERSION_CODE
        if (previous == now) return
        if (previous == 0) { // first run of the app, or the first one that knows about this check
            p.edit().putInt("last_build", now).putString("state", UpdateVerdict.State.Healthy.name).putString("detail", "first run").putLong("at", System.currentTimeMillis()).apply()
            return
        }
        val regression = Regression.run(RegressionCases.pure() + RegressionCases.device(c))
        val report = HealthRunner.quick(c)
        val vital = report.checks.count { it.level == Level.Fail && it.area in setOf("memory", "boundary") }
        val verdict = UpdateVerdict.decide(previous, now, regression.failed.size, vital)
        val detail = "from build $previous; " + if (verdict == UpdateVerdict.State.Healthy) "${regression.passed.size} regression cases passed" else
            (regression.failed.takeIf { it.isNotEmpty() }?.let { "regression failed: ${it.joinToString()}" } ?: "") + report.checks.filter { it.level == Level.Fail && it.area in setOf("memory", "boundary") }.joinToString { " ${it.name}: ${it.detail}" }
        p.edit().putInt("last_build", now).putString("state", verdict.name).putString("detail", detail.take(300)).putLong("at", System.currentTimeMillis()).apply()
        AuditLog.event(c, if (verdict == UpdateVerdict.State.Healthy) "update_verified" else "update_unhealthy")
        if (verdict == UpdateVerdict.State.Unhealthy) Diag.w("update: build $now did not pass its checks ($detail)")
    }

    fun last(c: Context): Last? {
        val p = prefs(c)
        val state = p.getString("state", null)?.let { s -> UpdateVerdict.State.entries.firstOrNull { it.name == s } } ?: return null
        return Last(p.getInt("last_build", 0), state, p.getString("detail", "").orEmpty(), p.getLong("at", 0))
    }
}

/** Counts quick restarts. Several in a row after a crash means "do the minimum": the optional background work waits. */
object SafeStart {
    private fun prefs(c: Context) = c.getSharedPreferences("safe_start", Context.MODE_PRIVATE)

    /** Records this start; true if the app should run in safe mode. */
    fun onStart(c: Context): Boolean {
        val p = prefs(c)
        val now = System.currentTimeMillis()
        val starts = CrashLoop.record(p.getString("starts", "").orEmpty().split(',').mapNotNull { it.toLongOrNull() }, now)
        val loop = CrashLoop.inLoop(starts, now, File(c.filesDir, "crash.txt").exists())
        p.edit().putString("starts", starts.joinToString(",")).putBoolean("safe", loop).apply()
        if (loop) { Diag.w("safe mode: ${starts.size} quick starts after a crash, optional work paused"); AuditLog.event(c, "safe_mode") }
        return loop
    }

    fun inSafeMode(c: Context) = prefs(c).getBoolean("safe", false)

    /** The app stayed up long enough: the loop is over. */
    fun stable(c: Context) { prefs(c).edit().putBoolean("safe", false).putString("starts", "").apply() }
}
