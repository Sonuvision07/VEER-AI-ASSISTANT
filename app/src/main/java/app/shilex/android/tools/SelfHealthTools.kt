package app.shilex.android.tools

import app.shilex.android.data.KeyVault
import app.shilex.android.health.Backup
import app.shilex.android.selfhealth.Boundary
import app.shilex.android.selfhealth.BoundaryStore
import app.shilex.android.selfhealth.HealthRunner
import app.shilex.android.selfhealth.SnapshotStore
import app.shilex.android.sync.SyncOffline
import app.shilex.android.sync.SyncRefused
import app.shilex.android.sync.SyncRunner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * VEER looking after itself. These tools can look and run a short fixed list of safe repairs. They cannot change a key, lock, permission,
 * risk level or approval, and cannot restore data or accept a new safety baseline: those buttons are in Settings, for the user only.
 */
object SelfHealthTools {
    fun all(): List<PhoneTool> = listOf(Check, Repair, BackupVerify)

    private object Check : PhoneTool {
        override val name = "health_check"
        override fun declaration() = Schema.function(
            name,
            "Checks VEER's own health. part=quick (default, offline): basics, memory database, storage, crashes and freezes, services, safety boundary, backups, last update, repeating errors. " +
                "part=deep: also the home AI server and sync server (speed, models installed) and the regression check. part=errors: error analysis with causes and fixes. part=regression: known-answer tests of the core rules. " +
                "part=boundary: whether the security and permission rules are still as strict as the saved baseline. Say what is wrong first and the fix next to it. " +
                "If the boundary is weaker, say so clearly: VEER cannot and will not change it, only the user can in Settings.",
            Schema.string("part", "quick, deep, errors, regression or boundary.", required = false),
        )

        override suspend fun run(args: JSONObject, host: ToolHost): JSONObject = withContext(Dispatchers.IO) {
            val c = host.context
            Results.done(
                when (args.text("part").lowercase().ifEmpty { "quick" }) {
                    "deep" -> HealthRunner.deep(c).text()
                    "errors" -> HealthRunner.errorText(c)
                    "regression" -> HealthRunner.regressionText(c)
                    "boundary" -> {
                        val s = HealthRunner.snapshot(c)
                        val base = BoundaryStore(c).baseline()
                        val weak = base?.let { Boundary.weakened(it, s) }.orEmpty()
                        "Safety boundary ${Boundary.fingerprint(s).take(8)}: ${Capabilities0.count} tools, ${s.selfWrites.size} need approval after outside text, app lock ${if (s.settings["app_lock"] == true) "on" else "off"}. " +
                            (if (base == null) "No baseline yet." else if (weak.isEmpty()) "Not weaker than the baseline." else "WEAKER than the baseline: ${weak.joinToString("; ")}.") +
                            " VEER cannot change any of this; only the user can accept a new baseline in Settings."
                    }
                    "quick" -> HealthRunner.quick(c).text()
                    else -> return@withContext Results.failed("bad_part", "Use quick, deep, errors, regression or boundary.")
                },
            )
        }

        private object Capabilities0 { val count get() = app.shilex.android.task.Capabilities.tools.size }
    }

    private object Repair : PhoneTool {
        override val name = "health_repair"
        override fun declaration() = Schema.function(
            name,
            "Runs the short list of safe self-repairs: reload memory from storage, bring the floating orb back, set the background timers again, retry the sync, trim old logs. " +
                "It touches nothing about security, keys, permissions or approvals. Use after health_check shows a problem these can fix.",
        )

        override suspend fun run(args: JSONObject, host: ToolHost): JSONObject = Results.done(withContext(Dispatchers.IO) { HealthRunner.repair(host.context) })
    }

    private object BackupVerify : PhoneTool {
        override val name = "backup_verify"
        override fun declaration() = Schema.function(
            name,
            "Proves the backups can be opened without restoring anything: the pre-update snapshot on the phone, and the newest cloud backup (needs internet and sync). " +
                "Restoring is only possible from Settings, never by voice.",
        )

        override suspend fun run(args: JSONObject, host: ToolHost): JSONObject = withContext(Dispatchers.IO) {
            val c = host.context
            val snap = when (val r = SnapshotStore(c).verify()) {
                null -> "Pre-update snapshot: none yet (one is taken before each update)."
                -1 -> "Pre-update snapshot: exists but CANNOT be read."
                else -> "Pre-update snapshot: readable, $r groups of data (build ${SnapshotStore(c).build()})."
            }
            val v = KeyVault(c)
            val cloud = if (!SyncRunner.configured(v)) "Cloud backup: sync is not set up." else try {
                val r = SyncRunner.transport(v).call("GET", "/backup/latest", null)
                val bytes = java.util.Base64.getDecoder().decode(r.optString("blob"))
                val plain = Backup.decrypt(bytes, (v.read(SyncRunner.PASS) ?: "").toCharArray())
                val groups = plain?.let { Backup.fromJson(String(it)) }?.size
                if (groups == null) "Cloud backup: found, but it CANNOT be opened with the sync passphrase." else "Cloud backup: opens fine, $groups groups of data."
            } catch (e: SyncOffline) {
                "Cloud backup: offline, not checked."
            } catch (e: SyncRefused) {
                "Cloud backup: the server has none yet or refused (${e.message})."
            } catch (e: Exception) {
                "Cloud backup: check failed (${e.javaClass.simpleName})."
            }
            Results.done("$snap\n$cloud")
        }
    }
}
