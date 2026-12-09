package app.shilex.android.tools

import app.shilex.android.sync.SyncRunner
import org.json.JSONObject

/** Keeps the phone, the PC and your own sync server in step. All of it is optional and never needed for local work. */
object SyncTools {
    fun all(): List<PhoneTool> = listOf(Now, Status, Task, Backup)

    private object Now : PhoneTool {
        override val name = "sync_now"
        override fun declaration() = Schema.function(name, "Syncs notes, knowledge, profile facts and routines with the user's other devices through their own sync server. Works only when sync is set up; offline it just says so.")
        override suspend fun run(args: JSONObject, host: ToolHost): JSONObject = Results.done(kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { SyncRunner.syncNow(host.context) })
    }

    private object Status : PhoneTool {
        override val name = "sync_status"
        override fun declaration() = Schema.function(name, "Says whether sync is set up on this phone and how many items are shared.")
        override suspend fun run(args: JSONObject, host: ToolHost): JSONObject = Results.done(SyncRunner.status(host.context))
    }

    private object Task : PhoneTool {
        override val name = "cloud_task"
        override fun declaration() = Schema.function(
            name,
            "Sends a small task to the PC through the sync server, or checks a result. send: kind is note (save a note), notes (list notes), find (search files by name) or status (PC status); the PC runs it within a minute if it is on. " +
                "result: pass the task id from send. The PC only runs these four kinds, nothing else.",
            Schema.string("action", "send or result.", required = true),
            Schema.string("kind", "note, notes, find or status."),
            Schema.string("text", "The note text or the search words."),
            Schema.string("id", "Task id for result."),
            Schema.string("device", "PC device name; default pc."),
        )

        override suspend fun run(args: JSONObject, host: ToolHost): JSONObject = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            when (args.text("action").lowercase()) {
                "send" -> {
                    val kind = args.text("kind").lowercase()
                    if (kind !in setOf("note", "notes", "find", "status")) return@withContext Results.failed("bad_kind", "Use note, notes, find or status.")
                    Results.done(SyncRunner.sendTask(host.context, args.text("device").ifBlank { "pc" }, kind, args.text("text")))
                }
                "result" -> {
                    val id = args.text("id")
                    if (!Regex("[a-f0-9]{24}").matches(id)) return@withContext Results.failed("bad_id", "Give the task id that send returned.")
                    Results.done(SyncRunner.taskResult(host.context, id))
                }
                else -> Results.failed("bad_action", "Use send or result.")
            }
        }
    }

    private object Backup : PhoneTool {
        override val name = "cloud_backup"
        override fun declaration() = Schema.function(name, "Uploads an encrypted backup of the phone's personal data to the user's own sync server. Restoring is only possible from Settings, never by voice.")
        override suspend fun run(args: JSONObject, host: ToolHost): JSONObject = Results.done(kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { SyncRunner.uploadBackup(host.context) })
    }
}
