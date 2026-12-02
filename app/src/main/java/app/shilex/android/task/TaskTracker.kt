package app.shilex.android.task

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.UUID

enum class TaskState { Understanding, Planning, AwaitingConfirmation, Executing, WaitingForYou, Completed, Failed }

/** [done]: null while it runs, then true or false. */
data class Step(val label: String, val done: Boolean? = null)

data class Task(
    val id: String,
    val title: String,
    val risk: Risk,
    val state: TaskState,
    val steps: List<Step>,
    /** What is true now, in plain words ("Opened in WhatsApp; you tap Send"). Never a guess. */
    val detail: String = "",
    val at: Long = System.currentTimeMillis(),
)

/**
 * The task the assistant is working on, for the Home screen. Built from what actually
 * happened (tool calls, their results, the Allow card), never from what the model says.
 *
 * A small, private on-device snapshot survives process death. Only task labels and outcomes
 * are saved: free-form detail text is deliberately excluded because it can contain private data.
 * An interrupted task is restored as WaitingForYou; no action is ever replayed automatically.
 */
object TaskTracker {
    private val _current = MutableStateFlow<Task?>(null)
    val current: StateFlow<Task?> = _current.asStateFlow()

    private val _history = MutableStateFlow<List<Task>>(emptyList())
    val history: StateFlow<List<Task>> = _history.asStateFlow()

    @Volatile private var turn = 0
    @Volatile private var taskTurn = -1
    @Volatile private var persistence: TaskPersistence? = null

    /** Attach once from the Android composition root; safe to call again after ViewModel recreation. */
    @Synchronized
    fun attach(context: Context) {
        if (persistence != null) return
        val store = TaskPersistence(context.applicationContext)
        persistence = store
        val saved = store.load()
        _history.value = saved.history
        _current.value = saved.current?.let(::recoverAfterRestart)
        persist()
    }

    /** The user spoke: a new request may begin. */
    fun heard() {
        turn++
    }

    @Synchronized
    fun step(tool: String, label: String) {
        val cap = Capabilities.of(tool)
        // One task per request: every tool call after the user spoke adds a step to it.
        _current.update { task ->
            if (task == null || taskTurn != turn) {
                taskTurn = turn
                Task(UUID.randomUUID().toString(), cap?.title ?: label, cap?.risk ?: Risk.Medium, TaskState.Executing, listOf(Step(label)))
            } else {
                task.copy(state = TaskState.Executing, steps = task.steps + Step(label), risk = maxOf(task.risk, cap?.risk ?: Risk.Low))
            }
        }
        persist()
    }

    /** The last step's outcome, from the tool's status. */
    @Synchronized
    fun result(tool: String, status: String, detail: String = "") {
        _current.update { task ->
            task ?: return@update null
            val ok = status in setOf("done", "needs_user_tap")
            val steps = task.steps.dropLast(1) + task.steps.last().copy(done = ok || status == "needs_clarification")
            val userFinishes = Capabilities.of(tool)?.finish == Finish.User
            val state = when {
                status == "needs_clarification" || status == "needs_permission" -> TaskState.Planning
                !ok -> TaskState.Failed
                status == "needs_user_tap" || userFinishes -> TaskState.WaitingForYou
                else -> TaskState.Completed
            }
            task.copy(state = state, steps = steps, detail = detail)
        }
        persist()
    }

    @Synchronized
    fun confirming(what: String) {
        _current.update { it?.copy(state = TaskState.AwaitingConfirmation, detail = what) }
        persist()
    }

    @Synchronized
    fun confirmed(allowed: Boolean) {
        _current.update {
            it?.copy(state = if (allowed) TaskState.Executing else TaskState.Failed, detail = if (allowed) "" else "You cancelled it.")
        }
        persist()
    }

    /** Something the phone checked afterwards, e.g. the message really appears in the chat. */
    @Synchronized
    fun verified(done: Boolean, detail: String) {
        _current.update {
            it?.copy(state = if (done) TaskState.Completed else TaskState.WaitingForYou, detail = detail)
        }
        persist()
    }

    /** Clear the visible task and its saved task history. */
    @Synchronized
    fun clear() {
        _current.value = null
        _history.value = emptyList()
        persist()
    }

    @Synchronized
    private fun persist() {
        val task = _current.value
        val history = if (task == null) {
            _history.value
        } else {
            (_history.value.filterNot { it.id == task.id } + task).takeLast(TaskPersistence.MAX_HISTORY)
                .also { _history.value = it }
        }
        persistence?.save(task, history)
    }

    private fun recoverAfterRestart(task: Task): Task = when (task.state) {
        TaskState.Completed, TaskState.Failed -> task.copy(detail = "")
        else -> task.copy(
            state = TaskState.WaitingForYou,
            detail = "VEER restarted. Review this interrupted task; no action was replayed.",
        )
    }
}

/**
 * Stops the same high-risk action running twice by mistake (a reconnect replaying a call,
 * the model repeating itself): an identical one within [windowMs] is refused.
 */
class DuplicateGuard(private val windowMs: Long = 90_000L, private val clock: () -> Long = System::currentTimeMillis) {
    private val recent = mutableMapOf<String, Long>()

    @Synchronized
    fun allow(tool: String, args: String): Boolean {
        val now = clock()
        recent.entries.removeAll { now - it.value > windowMs }
        val key = "$tool|$args"
        if (key in recent) return false
        recent[key] = now
        return true
    }

    /** The action failed or was cancelled, so trying again is fine. */
    @Synchronized
    fun forget(tool: String, args: String) {
        recent.remove("$tool|$args")
    }
}
