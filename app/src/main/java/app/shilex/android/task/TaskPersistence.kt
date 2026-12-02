package app.shilex.android.task

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Private, on-device task snapshots. Never syncs or stores free-form result details. */
internal class TaskPersistence(context: Context) {
    private val preferences = context.getSharedPreferences("agent_task_state", Context.MODE_PRIVATE)

    fun load(): TaskPersistenceCodec.Snapshot = runCatching {
        TaskPersistenceCodec.decode(preferences.getString(KEY, null))
    }.getOrDefault(TaskPersistenceCodec.Snapshot(null, emptyList()))

    fun save(current: Task?, history: List<Task>) {
        preferences.edit()
            .putString(KEY, TaskPersistenceCodec.encode(current, history))
            .apply()
    }

    companion object {
        const val MAX_HISTORY = 30
        private const val KEY = "snapshot_v1"
    }
}

/** Pure codec so task persistence and privacy guarantees can be regression-tested. */
internal object TaskPersistenceCodec {
    data class Snapshot(val current: Task?, val history: List<Task>)

    fun encode(current: Task?, history: List<Task>): String {
        val root = JSONObject()
            .put("version", 1)
            .put("current", current?.let(::toJson) ?: JSONObject.NULL)
            .put("history", JSONArray().apply {
                history.takeLast(TaskPersistence.MAX_HISTORY).forEach { put(toJson(it)) }
            })
        return root.toString()
    }

    fun decode(raw: String?): Snapshot {
        if (raw.isNullOrBlank()) return Snapshot(null, emptyList())
        val root = JSONObject(raw)
        val historyArray = root.optJSONArray("history") ?: JSONArray()
        val history = (0 until historyArray.length()).mapNotNull { index ->
            runCatching { fromJson(historyArray.getJSONObject(index)) }.getOrNull()
        }.takeLast(TaskPersistence.MAX_HISTORY)
        val current = if (root.isNull("current")) null else
            runCatching { fromJson(root.getJSONObject("current")) }.getOrNull()
        return Snapshot(current, history)
    }

    private fun toJson(task: Task): JSONObject = JSONObject()
        .put("id", task.id.take(80))
        .put("title", safeCapabilityLabel(task.title, "Assistant task"))
        .put("risk", task.risk.name)
        .put("state", task.state.name)
        .put("at", task.at)
        .put("steps", JSONArray().apply {
            task.steps.take(40).forEach { step ->
                put(JSONObject()
                    .put("label", safeCapabilityLabel(step.label, "Task step"))
                    .put("done", step.done?.let { it } ?: JSONObject.NULL))
            }
        })
    // Intentionally do not persist Task.detail: it can contain message text or other private data.

    private fun safeCapabilityLabel(value: String, fallback: String): String =
        Capabilities.tools.asSequence()
            .mapNotNull { Capabilities.of(it)?.title }
            .firstOrNull { it == value }
            ?: fallback

    fun recoverAfterRestart(task: Task): Task = when (task.state) {
        TaskState.Completed, TaskState.Failed -> task.copy(detail = "")
        else -> task.copy(
            state = TaskState.WaitingForYou,
            detail = "VEER restarted. Review this interrupted task; no action was replayed.",
        )
    }

    private fun fromJson(json: JSONObject): Task {
        val risk = runCatching { Risk.valueOf(json.optString("risk")) }.getOrDefault(Risk.Low)
        val state = runCatching { TaskState.valueOf(json.optString("state")) }.getOrDefault(TaskState.WaitingForYou)
        val stepsJson = json.optJSONArray("steps") ?: JSONArray()
        val steps = (0 until stepsJson.length()).mapNotNull { index ->
            val item = stepsJson.optJSONObject(index) ?: return@mapNotNull null
            val done = when {
                item.isNull("done") -> null
                else -> item.optBoolean("done")
            }
            Step(item.optString("label").take(160), done)
        }.take(40)
        return Task(
            id = json.optString("id").take(80),
            title = json.optString("title").take(120),
            risk = risk,
            state = state,
            steps = steps,
            detail = "",
            at = json.optLong("at", 0L),
        )
    }
}
