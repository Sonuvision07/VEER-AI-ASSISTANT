package app.shilex.android.assistant

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import app.shilex.android.Branding
import app.shilex.android.BuildConfig
import app.shilex.android.Diag
import app.shilex.android.MainActivity
import app.shilex.android.local.ActivityLog
import app.shilex.android.local.LocalActions
import app.shilex.android.local.LocalCommand
import app.shilex.android.local.LocalTurn
import app.shilex.android.local.MediaKey
import app.shilex.android.local.NavRouter
import app.shilex.android.local.SkippedSteps
import app.shilex.android.local.Steps
import app.shilex.android.learn.Habits
import app.shilex.android.data.Settings as AppSettings
import app.shilex.android.R
import app.shilex.android.control.ControlService
import app.shilex.android.control.LockedUse
import app.shilex.android.live.FunctionCall
import app.shilex.android.live.FunctionResult
import app.shilex.android.tools.AppTools
import app.shilex.android.tools.AgentTools
import app.shilex.android.tools.PaymentTools
import app.shilex.android.tools.HealthTools
import app.shilex.android.tools.BusinessTools
import app.shilex.android.tools.PcTools
import app.shilex.android.tools.BriefingTools
import app.shilex.android.tools.CodingTools
import app.shilex.android.tools.MoneyTools
import app.shilex.android.tools.SecurityTools
import app.shilex.android.tools.TelegramTools
import app.shilex.android.tools.VideoTools
import app.shilex.android.tools.LibraryTools
import app.shilex.android.tools.SelfHealthTools
import app.shilex.android.tools.SpeedTools
import app.shilex.android.tools.SyncTools
import app.shilex.android.tools.WorkforceTools
import app.shilex.android.tools.BookingTools
import app.shilex.android.tools.CalendarTools
import app.shilex.android.tools.ClockTools
import app.shilex.android.tools.CommsTools
import app.shilex.android.tools.DeviceTools
import app.shilex.android.tools.InfoTools
import app.shilex.android.tools.ImageTools
import app.shilex.android.tools.ListTools
import app.shilex.android.tools.MailTools
import app.shilex.android.tools.BrainTools
import app.shilex.android.tools.ChannelTools
import app.shilex.android.tools.CreatorTools
import app.shilex.android.tools.GrowthTools
import app.shilex.android.tools.DocTools
import app.shilex.android.tools.FinanceTools
import app.shilex.android.tools.DecisionTools
import app.shilex.android.tools.GuardTools
import app.shilex.android.tools.LayerTools
import app.shilex.android.tools.LocalBrainTools
import app.shilex.android.tools.SkillTools
import app.shilex.android.tools.WebTools
import app.shilex.android.tools.MeetingTools
import app.shilex.android.tools.MarketTools
import app.shilex.android.tools.MathTools
import app.shilex.android.tools.ProfileTools
import app.shilex.android.tools.VisionTools
import app.shilex.android.tools.MediaTools
import app.shilex.android.tools.MemoryTools
import app.shilex.android.tools.NotifyTools
import app.shilex.android.tools.ReminderTools
import app.shilex.android.tools.Results
import app.shilex.android.tools.ScreenTools
import app.shilex.android.tools.ToolHost
import app.shilex.android.task.Capabilities
import app.shilex.android.task.DuplicateGuard
import app.shilex.android.task.Finish
import app.shilex.android.task.Risk
import app.shilex.android.task.TaskTracker
import app.shilex.android.task.TurnTrust
import app.shilex.android.notify.Replies
import java.util.Collections
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import org.json.JSONArray
import org.json.JSONObject

/**
 * Runs the model's tool calls in order and answers them. Apps open only after the spoken
 * reply, one per turn; anything that sends or calls is finished by the user in that app.
 * Android blocks opening apps while JARVIS is in the background, so then a notification
 * waits for the user's tap instead.
 */
class ToolRunner(
    override val context: Context,
    override val http: OkHttpClient,
    private val scope: CoroutineScope,
    private val answer: (List<FunctionResult>) -> Unit,
    private val askPermission: (String) -> Unit,
    private val onScreen: () -> Boolean,
    private val note: (String) -> Unit,
    private val endSoon: () -> Unit,
) : ToolHost {
    private val tools = (
        CommsTools.all() + ClockTools.all() + ReminderTools.all() + MediaTools.all() + InfoTools.all() +
            // Play build: no tool lets Gemini read or operate the screen (Play's Accessibility policy).
            (if (BuildConfig.AI_SCREEN_CONTROL) ScreenTools.all() + BookingTools.all() else emptyList()) +
            AppTools.all() + DeviceTools.all() + NotifyTools.all() + CalendarTools.all() + MailTools.all() + MemoryTools.all() + ImageTools.all() + VisionTools.all() + MathTools.all() + MarketTools.all() + MeetingTools.all() + ProfileTools.all() + ListTools.all() + WebTools.all() + BrainTools.all() + CreatorTools.all() + GrowthTools.all() + DocTools.all() + FinanceTools.all() + GuardTools.all() + LocalBrainTools.all() + LayerTools.all() + DecisionTools.all() + SkillTools.all() +
            AgentTools.all() + PaymentTools.all() + HealthTools.all() + BusinessTools.all() + PcTools.all() + BriefingTools.all() + CodingTools.all() + MoneyTools.all() + SecurityTools.all() + TelegramTools.all() + VideoTools.all() + WorkforceTools.all() + SyncTools.all() + SpeedTools.all() + LibraryTools.all() + SelfHealthTools.all() + ChannelTools.all()
        ).associateBy { it.name }

    private val duplicates = DuplicateGuard()
    private val suspicion = app.shilex.android.security.Suspicion()
    private val failStreak = java.util.concurrent.ConcurrentHashMap<String, Int>()
    private val trust = TurnTrust()
    private val cancelled = Collections.synchronizedSet(mutableSetOf<String>())
    private class Pending(val intent: Intent, val label: String, val then: (suspend () -> String?)?)

    @Volatile private var pending: Pending? = null
    // What the user said and which tools ran since the last turn, for [afterTurn].
    private val heard = StringBuffer()
    @Volatile private var offDone = false
    @Volatile private var dictatingAt = -DICTATION_MS
    private val used = Collections.synchronizedList(mutableListOf<SkippedSteps.Used>())

    fun declarations(): JSONArray = JSONArray().apply {
        tools.values.filter { Capabilities.of(it.name) != null }.forEach { put(it.declaration()) }
    }

    fun handle(calls: List<FunctionCall>) {
        calls.forEach { used += SkippedSteps.Used(it.name, it.args.optString("action")) }
        if (calls.any { it.name in DICTATION_TOOLS }) dictatingAt = android.os.SystemClock.elapsedRealtime()
        scope.launch(Dispatchers.Default) {
            val batchStart = System.nanoTime()
            val results = runPlanned(calls) { call ->
                // Only tools in the capability registry run; the model can't invent others.
                val capability = Capabilities.of(call.name)
                val tool = tools[call.name]?.takeIf { capability != null }
                val args = call.args.toString()
                val sensitive = capability != null && capability.risk >= Risk.High
                val clean = trust.mayLearn
                val scopeNote = app.shilex.android.workforce.AgentScope.refusal(call.name)
                val response = if (tool == null) {
                    Results.failed("unknown_tool", "There is no tool called ${call.name}.")
                } else if (app.shilex.android.security.EmergencyStop.frozen(context) && call.name != "emergency_stop") {
                    Results.failed("frozen", "Emergency stop is on, so nothing can be done. Tell the user to tap Resume in Settings, Security.")
                } else if (scopeNote != null) {
                    Results.failed("outside_agent_scope", scopeNote)
                } else if (suspicion.paused() && (sensitive || capability!!.risk >= Risk.Medium)) {
                    Results.failed("paused", "Unusual activity was detected (too many risky or refused requests), so risky actions are paused for a few minutes. Tell the user and ask what they really want.")
                } else if ((failStreak[call.name] ?: 0) >= app.shilex.android.decision.DecisionRules.MAX_FAILS) {
                    Results.failed("stopped_repeating", "${call.name} failed ${app.shilex.android.decision.DecisionRules.MAX_FAILS} times in a row, so I stop trying it. Tell the user plainly what went wrong and ask what to change; don't try the same thing again until they speak.")
                } else if (LockedUse.locked(context) && !LockedUse.allowsTool(call.name)) {
                    Diag.i("tool: ${call.name} refused, phone locked")
                    Results.failed("locked", LockedUse.TOOL_REFUSAL)
                } else if (sensitive && !duplicates.allow(call.name, args)) {
                    Diag.w("tool: ${call.name} refused as a duplicate")
                    Results.failed("duplicate", "This exact action was just done. Tell the user; repeat only if they ask again in new words.")
                } else if (trust.verdict(capability!!) == TurnTrust.Verdict.AskUser && !allowedAfterScreen(capability.title)) {
                    Diag.i("tool: ${call.name} held, screen text was read this turn")
                    Results.failed(
                        "not_allowed",
                        "Screen text was read this turn, so this needed the user's Allow tap and it wasn't given. " +
                            "Ask the user in your own words whether they want it; do it only if they say so.",
                    )
                } else {
                    TaskTracker.step(call.name, capability.title)
                    try {
                        withTimeout(if (call.name == "hand_to_user") HANDOVER_TIMEOUT_MS else TIMEOUT_MS) { tool.run(call.args, this@ToolRunner) }
                    } catch (_: TimeoutCancellationException) {
                        Results.failed("timeout", "That took too long. Say so and offer to try again.")
                    } catch (e: Exception) {
                        Diag.w("tool: ${call.name} crashed: ${e.javaClass.simpleName}")
                        Results.failed("error", "Something went wrong on the phone. Say so plainly.")
                    }
                }
                Diag.i("tool: ${call.name} -> ${response.optString("status")} ${response.optString("code")}".trim())
                if (tool != null && response.optString("code") != "stopped_repeating") {
                    when (response.optString("status")) {
                        "failed" -> failStreak.merge(call.name, 1, Int::plus)
                        "done" -> failStreak.remove(call.name)
                    }
                }
                run {
                    val code = response.optString("code")
                    val outcome0 = response.optString("status")
                    if (code != "frozen" && code != "paused" &&
                        suspicion.note(sensitive, code in app.shilex.android.security.Suspicion.BLOCKED_CODES)
                    ) {
                        app.shilex.android.security.AuditLog.event(context, "suspicious_pause")
                        Diag.w("tool: unusual activity, risky actions paused")
                        ActivityLog.add(ActivityLog.Entry("Paused for 5 minutes", "Unusual activity: many risky or refused requests.", local = false))
                    }
                    if (capability != null && (capability.risk >= Risk.Medium || outcome0 != "done")) {
                        app.shilex.android.security.AuditLog.record(context, call.name, capability.risk.name, outcome0, code)
                    } else if (tool == null) {
                        app.shilex.android.security.AuditLog.record(context, call.name, "none", outcome0, code)
                    }
                }
                if (tool != null) trust.after(call.name)
                if (tool != null) app.shilex.android.health.MistakeLog.record(context.filesDir, call.name, response.optString("status"), response.optString("code"))
                val status = response.optString("status")
                if (status == "done" && clean) learnFrom(call)
                if (sensitive && status != "done" && status != "needs_user_tap") duplicates.forget(call.name, args)
                if (tool != null && response.optString("code") != "duplicate") {
                    val handover = capability?.handover.orEmpty().takeIf { status == "done" || status == "needs_user_tap" }.orEmpty()
                    TaskTracker.result(call.name, status, handover)
                }
                val outcome = if (capability?.finish == Finish.User && status == "done") "Opened; you finish it." else ActivityLog.statusLabel(status)
                ActivityLog.add(ActivityLog.Entry(capability?.title ?: ActivityLog.toolLabel(call.name), outcome, local = false))
                FunctionResult(call.id, call.name, response)
            }
            if (calls.size > 1) app.shilex.android.speed.Perf.record(app.shilex.android.speed.Op.MultiStep, (System.nanoTime() - batchStart) / 1_000_000)
            answer(results.filterNot { it.id in cancelled })
        }
    }

    /** Plain reads that sit next to each other run together; everything else runs one at a time, in order. Results keep the call order. */
    private suspend fun runPlanned(calls: List<FunctionCall>, one: suspend (FunctionCall) -> FunctionResult): List<FunctionResult> {
        val out = arrayOfNulls<FunctionResult>(calls.size)
        for (batch in app.shilex.android.speed.ParallelPlan.batches(calls.map { it.name })) {
            if (batch.size == 1) out[batch[0]] = one(calls[batch[0]])
            else kotlinx.coroutines.coroutineScope {
                batch.map { i -> i to async { one(calls[i]) } }.forEach { (i, d) -> out[i] = d.await() }
            }
        }
        return out.map { it!! }
    }

    fun cancel(ids: List<String>) {
        cancelled += ids
    }

    /** The user spoke or typed: their words lead again ([TurnTrust]) and may answer a reply read-back. */
    fun userSpoke(text: String = "") {
        failStreak.clear()
        trust.userSpoke()
        Replies.heard(text)
        heard.append(text)
        if (text.isNotBlank()) Habits.get(context).stopExpecting()
        offCommand(heard.toString())
        phoneCommand(heard.toString())
    }

    /** Numbers and taps have no Gemini tool: said in a chat, the chat ends and the phone does them. */
    private fun phoneCommand(said: String) {
        if (offDone || android.os.SystemClock.elapsedRealtime() - dictatingAt < DICTATION_MS) return
        val words = said.trim().split(Regex("\\s+"))
        val numbersOn = app.shilex.android.control.ControlService.instance?.numbers?.showing == true
        val tail = (1..minOf(4, words.size)).map { words.takeLast(it).joinToString(" ") }.firstOrNull { t ->
            when (NavRouter.match(t)) {
                LocalCommand.ShowNumbers, LocalCommand.HideNumbers, LocalCommand.ShowGrid -> true
                is LocalCommand.TapNumber -> numbersOn
                else -> false
            }
        } ?: return
        offDone = true
        android.os.Handler(android.os.Looper.getMainLooper()).post {
            Diag.i("tool: phone command in a Gemini chat, handing back to the phone")
            app.shilex.android.assistant.VoiceSession.get(context).stop("phone command")
            LocalTurn.get(context).takeOver(tail)
        }
    }

    /** "Turn off Jarvis" or "microphone off" said inside a Gemini chat works as it does on the phone. */
    private fun offCommand(said: String) {
        // While a message is being written, "Jarvis band karo" may be its words, not a command.
        if (offDone || android.os.SystemClock.elapsedRealtime() - dictatingAt < DICTATION_MS) return
        val words = app.shilex.android.local.HindiWords.latin(said).lowercase().replace(Regex("[^a-z ]"), " ").trim().split(Regex("\\s+"))
        val endings = (1..minOf(5, words.size)).map { words.takeLast(it).joinToString(" ") }
        val command = when {
            NavRouter.endsWithTurnOff(said) -> LocalCommand.TurnOff
            endings.any { NavRouter.match(it) == LocalCommand.HandsFreeOff } -> LocalCommand.HandsFreeOff
            // A plain "stop" ends the chat only (Gemini often mishears "Jarvis": "John Wick ban karo").
            endings.any { it in CHAT_STOPS } -> {
                offDone = true
                Diag.i("tool: chat ended by the user")
                return android.os.Handler(android.os.Looper.getMainLooper()).post {
                    app.shilex.android.assistant.VoiceSession.get(context).stop("user said stop")
                    LocalTurn.get(context).speak("Okay.")
                }.let { }
            }
            else -> return
        }
        offDone = true
        android.os.Handler(android.os.Looper.getMainLooper()).post {
            LocalTurn.get(context).speak(LocalActions(context).run(command).reply)
        }
    }

    /**
     * Gemini's turn ended: a simple phone action the user asked for alongside other requests,
     * which Gemini didn't touch, is done on the phone now and Gemini is told ([SkippedSteps]).
     */
    fun afterTurn() {
        Habits.get(context).stopExpecting() // only the first request's own tools teach its words
        val missed = SkippedSteps.find(heard.toString(), used.toList())
        // Numbers and names only: the plan's outline and the tools used, never the words.
        if (heard.isNotEmpty()) Diag.i("tool: turn check (${Steps.shape(heard.toString())}; tools ${used.joinToString { it.tool }.ifEmpty { "none" }})")
        heard.setLength(0)
        used.clear()
        offDone = false
        if (missed.isEmpty()) return
        Diag.i("tool: Gemini skipped ${missed.size} phone step(s); the phone did them")
        val actions = LocalActions(context)
        android.os.Handler(android.os.Looper.getMainLooper()).post {
            val done = missed.filter { runCatching { !actions.run(it).reply.startsWith("Sorry") }.getOrDefault(false) }
            if (done.isNotEmpty()) {
                note("The user also asked for this and the phone has now done it: ${done.joinToString(" and ") { SkippedSteps.describe(it) }}. Tell them in one short sentence.")
            }
        }
    }

    /** JARVIS's own Allow card, which only a finger can press. No card (control off): not allowed. */
    private suspend fun allowedAfterScreen(title: String): Boolean {
        val overlay = ControlService.instance?.overlay?.takeUnless { it.stopped } ?: return false
        return overlay.confirm("$title (asked after reading the screen)")
    }

    /** Opens the app a tool queued, once the reply has been spoken. */
    fun openPending() {
        val open = pending ?: return
        pending = null
        if (!canOpenApps()) {
            offerTap(open.intent, open.label)
            return
        }
        Diag.i("tool: opening ${open.label}")
        if (start(open.intent)) open.then?.let { after -> scope.launch { after()?.let(note) } }
    }

    /** A phone command Gemini carried out: counts as use, and teaches the words that led to it. */
    private fun learnFrom(call: FunctionCall) {
        if (!AppSettings(context).learning) return
        val command = when (call.name) {
            "device_control" -> DeviceTools.command(call.args.optString("action"), call.args.optInt("percent", -1))
            "open_app" -> call.args.optString("name").trim().lowercase().takeIf { it.isNotEmpty() }?.let { LocalCommand.OpenApp(it) }
            "media_control" -> MediaKey.entries.firstOrNull { it.name.equals(call.args.optString("action"), ignoreCase = true) }?.let { LocalCommand.Media(it) }
            else -> null
        } ?: return
        val habits = Habits.get(context)
        habits.learn(command)
        habits.record(command, java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY))
    }

    fun reset() {
        pending = null
        cancelled.clear()
        trust.userSpoke()
    }

    override fun openApp(intent: Intent, label: String, done: String, then: (suspend () -> String?)?): JSONObject {
        if (pending != null) {
            return Results.failed(
                "one_app_per_turn",
                "Another app is already opening this turn. Tell the user to ask for this one after.",
            )
        }
        if (!canOpenApps()) return offerTap(intent, label)
        pending = Pending(intent, label, then)
        return Results.done(done)
    }

    override fun endSessionSoon() = endSoon()

    override fun startNow(intent: Intent, label: String, done: String): JSONObject = when {
        !canOpenApps() -> offerTap(intent, label)
        start(intent) -> Results.done(done)
        else -> Results.failed("no_app", "The phone's $label app didn't accept it.")
    }

    override fun hasPermission(permission: String): Boolean =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    override fun requestPermission(permission: String) {
        askPermission(permission)
        // Android shows the prompt only on JARVIS's own screen; from the orb or the wake word, bring it up.
        if (!onScreen()) start(Intent(context, MainActivity::class.java))
    }

    // Android lets apps with a running Accessibility service open other apps from the background.
    private fun canOpenApps() = onScreen() || ControlService.instance != null || Settings.canDrawOverlays(context)

    /** A heads-up notification that opens [intent] when tapped (Android allows that). */
    private fun offerTap(intent: Intent, label: String): JSONObject {
        if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) {
            Diag.w("tool: can't open $label from the background, notifications off")
            return Results.failed(
                "background",
                "Android doesn't let ${Branding.ASSISTANT_NAME} open $label from the background. Ask the user to open ${Branding.ASSISTANT_NAME} and repeat.",
            )
        }
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(TAP_CHANNEL, "Open apps", NotificationManager.IMPORTANCE_HIGH))
        val tap = PendingIntent.getActivity(
            context,
            TAP_ID,
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(context, TAP_CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Open $label")
            .setContentText("Tap to finish what you asked.")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(tap)
            .setAutoCancel(true)
            .setTimeoutAfter(TAP_TIMEOUT_MS)
            .build()
        manager.notify(TAP_ID, notification)
        Diag.i("tool: $label waits for a tap (background)")
        return Results.needsTap(label)
    }

    private fun start(intent: Intent): Boolean = try {
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (_: ActivityNotFoundException) {
        Diag.w("tool: no app for ${intent.action}")
        false
    } catch (_: SecurityException) {
        Diag.w("tool: not allowed to open ${intent.action}")
        false
    }

    companion object {
        /** Tools that take the user's words as content (a message, typed text). */
        private val DICTATION_TOOLS = setOf("reply_prepare", "reply_send", "whatsapp_send", "sms_send", "email_compose", "ui_type", "telegram_post", "telegram_queue_add")
        private const val DICTATION_MS = 60_000L
        private val CHAT_STOPS = setOf("band karo", "ban karo", "bandh karo", "band kar do", "bas", "bas karo", "stop", "stop it", "bye", "that s all", "thats all", "goodbye")

        /** What the model is told after the user answered a permission request. */
        fun permissionNote(permission: String, granted: Boolean): String {
            val what = permission.substringAfterLast('.').replace('_', ' ').lowercase()
            Diag.i("permission: $what ${if (granted) "allowed" else "denied"}")
            return if (granted) {
                "The user allowed $what. Continue the request that needed it."
            } else {
                "The user did not allow $what. Say that this request can't be done without it."
            }
        }

        private const val TIMEOUT_MS = 45_000L // covers waiting for the user's Allow
        private const val HANDOVER_TIMEOUT_MS = 160_000L // the user's turn on a payment or login screen
        private const val TAP_CHANNEL = "open_apps"
        private const val TAP_ID = 2
        private const val TAP_TIMEOUT_MS = 2 * 60_000L
    }
}
