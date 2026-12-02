package app.shilex.android.task

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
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
 * Tracks only actions and outcomes observed by the phone. The private journal survives process
 * death; unfinished work is restored as WaitingForYou, never silently replayed.
 */
object TaskTracker {
    private val _current = MutableStateFlow<Task?>(null)
    val current: StateFlow<Task?> = _current.asStateFlow()
    private val _history = MutableStateFlow<List<Task>>(emptyList())
    val history: StateFlow<List<Task>> = _history.asStateFlow()
    @Volatile private var turn = 0
    @Volatile private var taskTurn = -1
    @Volatile private var persistence: TaskPersistence? = null

    /** Call once from the Application/Activity before tools can run. Safe to call again. */
    @Synchronized
    fun initialize(context: Context) {
        if (persistence != null) return
        val store = TaskPersistence(context.applicationContext)
        persistence = store
        _history.value = store.history()
        val restored = store.current()
        _current.value = restored?.let { task ->
            if (task.state in setOf(TaskState.Executing, TaskState.AwaitingConfirmation, TaskState.Understanding)) {
                task.copy(
                    state = TaskState.WaitingForYou,
                    detail = "VEER restarted. Check this task before continuing; no action was replayed.",
                )
            } else task
        }
        _current.value?.let(::record)
    }

    /** The user spoke: a new request may begin. */
    fun heard() {
        turn++
    }

    fun step(tool: String, label: String) = change { task ->
        val cap = Capabilities.of(tool)
        // One task per request: every tool call after the user spoke adds a step to it.
        if (task == null || taskTurn != turn) {
            taskTurn = turn
            Task(UUID.randomUUID().toString(), cap?.title ?: label, cap?.risk ?: Risk.Medium, TaskState.Executing, listOf(Step(label)))
        } else {
            task.copy(state = TaskState.Executing, steps = task.steps + Step(label), risk = maxOf(task.risk, cap?.risk ?: Risk.Low))
        }
    }

    /** The last step's outcome, from the tool's status. */
    fun result(tool: String, status: String, detail: String = "") = change { task ->
        task ?: return@change null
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

    fun confirming(what: String) = change { it?.copy(state = TaskState.AwaitingConfirmation, detail = what) }

    fun confirmed(allowed: Boolean) = change {
        it?.copy(state = if (allowed) TaskState.Executing else TaskState.Failed, detail = if (allowed) "" else "You cancelled it.")
    }

    /** Something the phone checked afterwards, e.g. the message really appears in the chat. */
    fun verified(done: Boolean, detail: String) = change {
        it?.copy(state = if (done) TaskState.Completed else TaskState.WaitingForYou, detail = detail)
    }

    /** Hides the current task card but deliberately keeps its journal entry. */
    @Synchronized
    fun clear() {
        _current.value = null
        persistence?.clearCurrent()
    }

    @Synchronized
    private fun change(transform: (Task?) -> Task?) {
        val next = transform(_current.value)
        _current.value = next
        if (next != null) record(next)
    }

    private fun record(task: Task) {
        val next = (_history.value.filterNot { it.id == task.id } + task).takeLast(50)
        _history.value = next
        persistence?.save(task)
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
