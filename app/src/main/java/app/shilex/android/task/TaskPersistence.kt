package app.shilex.android.task

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

/**
 * Private, on-device task journal. It stores only the task steps and their observed outcomes;
 * it never stores chat transcripts, API keys, or tool arguments.
 */
internal class TaskPersistence(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences("task_journal", Context.MODE_PRIVATE)

    fun history(): List<Task> = decodeList(prefs.getString(KEY_HISTORY, "[]"))

    fun current(): Task? = prefs.getString(KEY_CURRENT, null)?.let(::decode)

    fun save(task: Task) {
        val next = (history().filterNot { it.id == task.id } + task).takeLast(MAX_HISTORY)
        prefs.edit()
            .putString(KEY_CURRENT, encode(task).toString())
            .putString(KEY_HISTORY, JSONArray(next.map(::encode)).toString())
            .apply()
    }

    fun clearCurrent() {
        prefs.edit().remove(KEY_CURRENT).apply()
    }

    private fun encode(task: Task) = JSONObject()
        .put("id", task.id)
        .put("title", task.title)
        .put("risk", task.risk.name)
        .put("state", task.state.name)
        .put("detail", task.detail)
        .put("at", task.at)
        .put("steps", JSONArray(task.steps.map { step ->
            JSONObject().put("label", step.label).put("done", step.done)
        }))

    private fun decode(value: String): Task? = runCatching {
        val o = JSONObject(value)
        val steps = o.optJSONArray("steps") ?: JSONArray()
        Task(
            id = o.getString("id"),
            title = o.getString("title"),
            risk = Risk.valueOf(o.getString("risk")),
            state = TaskState.valueOf(o.getString("state")),
            steps = (0 until steps.length()).mapNotNull { i ->
                steps.optJSONObject(i)?.let { s ->
                    Step(s.optString("label"), if (s.isNull("done")) null else s.optBoolean("done"))
                }
            },
            detail = o.optString("detail"),
            at = o.optLong("at", System.currentTimeMillis()),
        )
    }.getOrNull()

    private fun decodeList(raw: String?): List<Task> = runCatching {
        val array = JSONArray(raw ?: "[]")
        (0 until array.length()).mapNotNull { i ->
            array.optJSONObject(i)?.let { decode(it.toString()) }
        }
    }.getOrDefault(emptyList())

    private companion object {
        const val KEY_CURRENT = "current"
        const val KEY_HISTORY = "history"
        const val MAX_HISTORY = 50
    }
}
