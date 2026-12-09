package app.shilex.android.agent

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import app.shilex.android.Branding
import app.shilex.android.Diag
import app.shilex.android.MainActivity
import app.shilex.android.R
import app.shilex.android.data.KeyVault
import app.shilex.android.memory.Knowledge
import app.shilex.android.memory.MemoryStore
import app.shilex.android.telegram.GeminiText
import java.util.UUID
import app.shilex.android.workforce.AgentLog
import app.shilex.android.workforce.LogEntry
import app.shilex.android.workforce.WorkforceRules
import kotlin.concurrent.thread

/**
 * Long goals the assistant works on by itself: plan once, then one step per wake-up, in the
 * background. It only thinks, researches (Gemini with Google Search) and writes; it never sends,
 * pays or logs in. The result arrives as a notification and goes into the knowledge base.
 */
class MissionRunner(private val context: Context) {
    private val prefs = context.getSharedPreferences("missions", Context.MODE_PRIVATE)
    private val alarms = context.getSystemService(AlarmManager::class.java)

    @Synchronized fun all(): List<Mission> = MissionRules.decode(prefs.getString("all", null))

    @Synchronized private fun save(list: List<Mission>) {
        prefs.edit().putString("all", MissionRules.encode(list.sortedBy { it.createdAt }.takeLast(MissionRules.MAX_MISSIONS))).apply()
    }

    @Synchronized private fun update(id: String, change: (Mission) -> Mission) = save(all().map { if (it.id == id) change(it) else it })

    fun start(goal: String): Mission {
        val mission = Mission(UUID.randomUUID().toString(), goal.take(MissionRules.MAX_GOAL), MState.Planning)
        save(all().filter { !it.active } + all().filter { it.active } + mission)
        wake(2_000)
        return mission
    }

    fun cancel(id: String) = update(id) { if (it.active) it.copy(state = MState.Cancelled) else it }

    fun clearFinished() = save(all().filter { it.active })

    /** Re-arms the wake-up after a reboot or app start if something is still running. */
    fun rearm() {
        if (all().any { it.active }) wake(30_000)
    }

    /** One unit of work on the oldest active mission. Blocking; runs off the main thread. */
    internal fun tick() {
        if (app.shilex.android.security.EmergencyStop.frozen(context)) return
        val mission = all().firstOrNull { it.active } ?: return
        val ai = GeminiText(KeyVault(context))
        if (!ai.available) {
            update(mission.id) { it.copy(state = MState.Failed, summary = "No Gemini key in the app.") }
            return notify(mission.goal, "I couldn't work on it: no Gemini key in the app.")
        }
        try {
            when {
                mission.state == MState.Planning -> {
                    val team = WorkforceRules.isTeam(mission.goal)
                    var steps = MissionRules.parsePlan(ai.ask(MissionRules.planPrompt(mission.goal)))
                    // The Mission Controller always has a plan: its own assignment when the model's plan can't be read, and Quality last.
                    if (team) steps = WorkforceRules.withQuality(steps.ifEmpty { WorkforceRules.fallbackPlan(mission.goal) }, mission.goal)
                    if (steps.isEmpty()) throw IllegalStateException("no plan")
                    update(mission.id) { it.copy(state = MState.Running, steps = steps, failures = 0) }
                }
                MissionRules.nextIndex(mission) != null -> {
                    val i = MissionRules.nextIndex(mission)!!
                    val team = WorkforceRules.isTeam(mission.goal)
                    val prompt = if (team) WorkforceRules.stepPrompt(mission, i) else MissionRules.stepPrompt(mission, i)
                    val step = mission.steps[i]
                    val answer = if (step.role == Role.Researcher) ai.search(step.text + " (context: ${mission.goal.removePrefix(WorkforceRules.TEAM_PREFIX)})") else ai.ask(prompt)
                    if (!team) {
                        update(mission.id) { MissionRules.withResult(it, i, answer) }
                    } else {
                        // Each agent has a measurable result: a first miss gets one retry with the reason, a second miss is kept but flagged.
                        val (ok, why) = WorkforceRules.measure(step.role, answer)
                        if (!ok && step.tries < 1) {
                            update(mission.id) { WorkforceRules.withRetry(it, i, why) }
                        } else {
                            update(mission.id) { WorkforceRules.withMeasured(it, i, answer, ok) }
                            AgentLog(context).add(LogEntry(step.role.id, mission.goal.removePrefix(WorkforceRules.TEAM_PREFIX).take(80), step.text.take(100), ok, step.tries + 1, System.currentTimeMillis()))
                        }
                    }
                }
                !mission.checked && !WorkforceRules.isTeam(mission.goal) -> {
                    // Before calling it done: check the work against the goal once, and add up to two steps if something is missing.
                    val more = runCatching { MissionRules.parseReview(ai.ask(MissionRules.reviewPrompt(mission), deep = true)) }.getOrDefault(emptyList())
                    update(mission.id) { it.copy(checked = true, steps = it.steps + more) }
                }
                else -> {
                    val prompt = when {
                        WorkforceRules.isTeam(mission.goal) -> WorkforceRules.summaryPrompt(mission)
                        MissionRules.isPipeline(mission.goal) -> MissionRules.pipelineSummaryPrompt(mission)
                        MissionRules.isResearch(mission.goal) -> MissionRules.researchSummaryPrompt(mission)
                        else -> MissionRules.summaryPrompt(mission)
                    }
                    val summary = ai.ask(prompt, deep = true).trim().take(MissionRules.summaryLimit(mission.goal))
                    update(mission.id) { it.copy(state = MState.Done, summary = summary) }
                    runCatching {
                        MemoryStore(context).addKnowledge(Knowledge((if (WorkforceRules.isTeam(mission.goal)) "Team: " + mission.goal.removePrefix(WorkforceRules.TEAM_PREFIX).take(60) else if (MissionRules.isPipeline(mission.goal)) "Creator plan: " + mission.goal.removePrefix(MissionRules.PIPELINE_PREFIX).take(60) else if (MissionRules.isResearch(mission.goal)) "Research: " + mission.goal.removePrefix(MissionRules.RESEARCH_PREFIX).take(60) else "Mission: " + mission.goal.take(60)), summary, System.currentTimeMillis()))
                    }
                    notify(mission.goal, summary)
                }
            }
        } catch (e: Exception) {
            Diag.w("mission: step failed (${Diag.clean(e.message)})")
            val failures = mission.failures + 1
            if (failures >= MissionRules.MAX_FAILURES) {
                update(mission.id) { it.copy(state = MState.Failed, failures = failures, summary = "Stopped after repeated errors.") }
                notify(mission.goal, "I had to stop: Gemini kept failing. Open the app and start it again later.")
            } else {
                update(mission.id) { it.copy(failures = failures) }
            }
        }
        if (all().any { it.active }) wake(20_000)
    }

    private fun wake(delayMs: Long) {
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, System.currentTimeMillis() + delayMs, pending())
    }

    private fun notify(goal: String, text: String) {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "Missions", NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("${Branding.ASSISTANT_NAME}: " + goal.take(50))
            .setContentText(text.lineSequence().firstOrNull().orEmpty())
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(open).setAutoCancel(true).build()
        runCatching { manager.notify(goal.hashCode(), n) }.onFailure { Diag.w("mission: notification blocked") }
    }

    private fun pending(): PendingIntent = PendingIntent.getBroadcast(
        context, 7600, Intent(context, MissionReceiver::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private companion object {
        const val CHANNEL = "missions"
    }

    class MissionReceiver : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val result = goAsync()
            thread {
                try {
                    MissionRunner(context.applicationContext).tick()
                } finally {
                    result.finish()
                }
            }
        }
    }

    class BootReceiver : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == Intent.ACTION_BOOT_COMPLETED) MissionRunner(context.applicationContext).rearm()
        }
    }
}
