package app.shilex.android.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.withContext
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.shilex.android.BuildConfig
import app.shilex.android.Branding
import app.shilex.android.assistant.ChatMemory
import app.shilex.android.briefing.MorningBrief
import app.shilex.android.calendar.MeetingAlerts
import app.shilex.android.assistant.AssistantViewModel
import app.shilex.android.data.Settings as AppSettings
import app.shilex.android.memory.MemoryStore
import app.shilex.android.notify.NotificationWatch
import app.shilex.android.orb.FloatingOrb
import app.shilex.android.video.VoicePreview
import kotlinx.coroutines.launch
import app.shilex.android.wake.WakePhrase
import app.shilex.android.wake.WakeWordModel

@Composable
fun SettingsScreen(assistant: AssistantViewModel) {
    val context = LocalContext.current
    val prefs = remember { AppSettings(context) }
    val wakeOn by assistant.wakeWord.collectAsStateWithLifecycle()
    var localOn by remember { mutableStateOf(assistant.localCommands) }
    var networkOn by remember { mutableStateOf(assistant.networkSpeech) }
    var engine by remember { mutableStateOf(assistant.speechEngine) }
    var batteryExempt by remember { mutableStateOf(assistant.batteryExempt) }
    LifecycleResumeEffect(Unit) {
        batteryExempt = assistant.batteryExempt
        engine = assistant.speechEngine
        onPauseOrDispose { }
    }
    val open = { action: String -> context.startActivity(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        Text("Settings", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(top = 12.dp))

        Section("Gemini") {
            val state by assistant.state.collectAsStateWithLifecycle()
            if (state.hasKey) {
                InfoRow("API key", "Your own key, encrypted with Android Keystore on this phone. Used only for requests the phone can't handle. Gemini usage counts against your key's limits.") {
                    TextButton(onClick = {
                        assistant.forgetKey()
                        assistant.addingKey = true
                    }) { Text("Replace") }
                }
            } else {
                InfoRow("API key", "Not added. Hands-free, voice navigation and phone commands work without it; questions and messages need your own Gemini key.") {
                    TextButton(onClick = { assistant.addingKey = true }) { Text("Add") }
                }
            }
            InfoRow("Default assistant", "Long-press Home or swipe from a corner to talk.") {
                TextButton(onClick = { open(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS) }) { Text("Open") }
            }
        }

        Section("Conversation") {
            LanguageRow(assistant.replyLanguage) { assistant.replyLanguage = it }
            var voice by remember { mutableStateOf(prefs.voice) }
            var previewNote by remember { mutableStateOf("") }
            val previewScope = androidx.compose.runtime.rememberCoroutineScope()
            InfoRow(
                "Voice",
                "$voice. Tap Hear it to listen, Next for another voice. Used from the next time ${Branding.ASSISTANT_NAME} starts talking.",
            ) {
                Row {
                    TextButton(onClick = {
                        voice = VOICES[(VOICES.indexOf(voice) + 1) % VOICES.size]
                        prefs.voice = voice
                        previewNote = ""
                    }) { Text("Next") }
                    TextButton(onClick = {
                        previewNote = "Playing..."
                        previewScope.launch { previewNote = VoicePreview.play(context, voice) ?: "" }
                    }) { Text("Hear it") }
                }
            }
            if (previewNote.isNotBlank()) Text(previewNote, style = MaterialTheme.typography.bodySmall)
            var talkOn by remember { mutableStateOf(assistant.talkOver) }
            SwitchRow(
                "Talk over ${Branding.ASSISTANT_NAME}",
                "Speak while it answers to cut it off, also on the loudspeaker. An echo canceller on this phone removes its own voice first. Turn off if it cuts itself off.",
                talkOn,
            ) {
                talkOn = it
                assistant.talkOver = it
            }
            var waveOn by remember { mutableStateOf(assistant.waveToStop) }
            SwitchRow(
                "Wave to interrupt",
                "Wave a hand over the top of the phone while ${Branding.ASSISTANT_NAME} speaks to cut it off. With headphones you can also just talk over it.",
                waveOn,
            ) {
                waveOn = it
                assistant.waveToStop = it
            }
        }

        LockScreenSection()

        Section("Backup") { BackupRows2(context) }
        Section("Sync (phone, PC, cloud)") { SyncRows(context) }
        Section("Health") { HealthRows(context) }

        Section("Live camera") {
            InfoRow(
                "Live camera",
                "Camera khula rehta hai aur Jarvis dekhta rehta hai, par tabhi bolta hai jab aap puchho (\"ye kya hai?\"). Tasveer ~1 baar/second Gemini ko jaati hai, " +
                    "sirf jab ye screen khuli ho; 5 minute baad apne aap band. Kuch save nahi hota. Ya bolo: \"camera chalu karo\".",
            ) {
                TextButton(onClick = { context.startActivity(Intent(context, LiveCameraActivity::class.java)) }) { Text("Chalu karo") }
            }
        }

        Section("Missions") { MissionRows(context) }

        Section("My PC") { PcRows(context) }

        Section("Backup AI") { BackupRows(context) }

        Section("Real voice (ElevenLabs)") { ElevenRows(context, prefs) }

        Section("My voice") { MyVoiceRows(context, prefs) }

        Section("Floating orb") {
            var orbOn by remember { mutableStateOf(prefs.floatingOrb && FloatingOrb.allowed(context)) }
            LifecycleResumeEffect(Unit) {
                orbOn = prefs.floatingOrb && FloatingOrb.allowed(context)
                onPauseOrDispose { }
            }
            SwitchRow(
                "Use ${Branding.ASSISTANT_NAME} over any app",
                "A small orb floats over your apps. Tap to talk, double-tap to type, drag to move. " +
                    "Needs \"Display over other apps\"; it hides while ${Branding.ASSISTANT_NAME} is open.",
                orbOn,
            ) { on ->
                prefs.floatingOrb = on
                orbOn = on && FloatingOrb.allowed(context)
                if (on && !FloatingOrb.allowed(context)) {
                    context.startActivity(
                        Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}"))
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    )
                }
                FloatingOrb.sync(context)
            }
        }

        Section("Notifications") {
            var notifyOn by remember { mutableStateOf(NotificationWatch.allowed(context)) }
            LifecycleResumeEffect(Unit) {
                notifyOn = NotificationWatch.allowed(context)
                onPauseOrDispose { }
            }
            InfoRow(
                "What did I miss?",
                (if (notifyOn) "On. " else "Off. ") +
                    "Ask \"what did I miss?\" and hear messages from people first. Notifications stay in memory on this " +
                    "phone; Gemini gets a short summary only when you ask, with codes hidden.",
            ) {
                TextButton(onClick = { open(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS) }) { Text(if (notifyOn) "Change" else "Turn on") }
            }
        }

        Section("Look") {
            var name by remember { mutableStateOf(LookState.name) }
            var mode by remember { mutableStateOf(LookState.mode) }
            InfoRow("Theme", "Pearl is clean white and violet-blue; Matrix Green is black with green code light; Ivory Gold is warm cream and gold.")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                LookName.values().forEach { option ->
                    FilterChip(
                        selected = name == option,
                        onClick = { name = option; LookState.choose(context, newName = option) },
                        label = { Text(option.label) },
                    )
                }
            }
            InfoRow("Mode", "Dark, light, or follow the phone's setting.")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                LookMode.values().forEach { option ->
                    FilterChip(
                        selected = mode == option,
                        onClick = { mode = option; LookState.choose(context, newMode = option) },
                        label = { Text(option.label) },
                    )
                }
            }
        }

        TelegramSection()

        CodingSection()

        VideoEditorSection()

        Section("Morning briefing") {
            val brief = remember { MorningBrief(context) }
            var briefOn by remember { mutableStateOf(brief.enabled) }
            var briefHour by remember { mutableStateOf(brief.hour) }
            SwitchRow(
                "Daily briefing",
                "Every day at $briefHour:00 a notification with the weather, today's calendar, reminders, to-do list and finished missions, with a Sunao button that reads it aloud. " +
                    "Or just say \"good morning\" to ${Branding.ASSISTANT_NAME}.",
                briefOn,
            ) {
                briefOn = it
                brief.configure(it, briefHour)
            }
            var autoSay by remember { mutableStateOf(brief.autoSpeak) }
            SwitchRow(
                "Khud bolo",
                "Brief ke samay notification ke saath wo apne aap bol bhi deta hai (Sunao dabaye bina). Phone silent ya vibrate par ho to nahi bolta. " +
                    "ElevenLabs on ho to usi awaaz me, warna phone ki awaaz me.",
                autoSay,
            ) { autoSay = it; brief.autoSpeak = it }
            val scopeB = androidx.compose.runtime.rememberCoroutineScope()
            var hearing by remember { mutableStateOf(false) }
            InfoRow("Abhi sunao", "Aaj ka brief abhi bol ke sunata hai: mausam, calendar, reminders, to-do aur missions. Gemini key ho to bolchaal ki bhasha me.") {
                TextButton(enabled = !hearing, onClick = {
                    hearing = true
                    scopeB.launch {
                        val said = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching { brief.spoken() }.getOrDefault("") }
                        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { app.shilex.android.briefing.BriefSpeaker.speakBest(context, said) }
                        hearing = false
                    }
                }) { Text(if (hearing) "..." else "Sunao") }
            }
            InfoRow("Briefing time", "$briefHour:00") {
                TextButton(onClick = {
                    briefHour = if (briefHour >= 10) 5 else briefHour + 1
                    brief.configure(briefOn, briefHour)
                }) { Text("Change") }
            }
        }

        Section("Meeting heads-up") {
            val alerts = remember { MeetingAlerts(context) }
            var alertsOn by remember { mutableStateOf(alerts.enabled) }
            val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { granted ->
                val ok = granted[Manifest.permission.READ_CALENDAR] == true
                alerts.setEnabled(ok)
                alertsOn = ok
            }
            SwitchRow(
                "Tell me before meetings",
                "A notification 10 minutes before each calendar event. Needs calendar access and notifications; " +
                    "the calendar is read on this phone only.",
                alertsOn,
            ) { on ->
                if (on) {
                    ask.launch(arrayOf(Manifest.permission.READ_CALENDAR, Manifest.permission.POST_NOTIFICATIONS))
                } else {
                    alerts.setEnabled(false)
                    alertsOn = false
                }
            }
        }

        HandsFreeSection(assistant, wakeOn)

        Section("Local commands") {
            SwitchRow(
                "Handle simple commands on the phone",
                "Volume, music, flashlight, apps, time, timers and alarms run here, without Gemini.",
                localOn,
            ) {
                localOn = it
                assistant.localCommands = it
            }
            SwitchRow(
                "Use the phone's speech service",
                "Better Hinglish, but sends what you say after the wake word to that service (usually Google) and needs internet. Off: speech stays on this phone.",
                networkOn,
                enabled = localOn,
            ) {
                networkOn = it
                assistant.networkSpeech = it
                engine = assistant.speechEngine
            }
            InfoRow("Speech heard by", engineText(engine))
        }

        BriefingSection()

        Section("Personalization") {
            RoutinesRows()
            var learnOn by remember { mutableStateOf(assistant.learning) }
            var learned by remember { mutableStateOf(assistant.learnedSummary()) }
            SwitchRow(
                "Learn from how I use ${Branding.ASSISTANT_NAME}",
                "Kept only on this phone: which commands you use and when, and your own phrases once Gemini has understood them. Never contacts.",
                learnOn,
            ) {
                learnOn = it
                assistant.learning = it
            }
            var learnChats by remember { mutableStateOf(prefs.learnFromChats) }
            SwitchRow(
                "Learn facts from my chats",
                "Jab chat khatam hota hai, aapne jo apne baare me bola (naam, kaam, pasand) uski 3 tak lasting baatein Gemini se chhanti jati hain aur profile me judti hain. Passwords/codes nahi. Settings → Privacy me dekh ya mita sakte ho.",
                learnChats,
            ) { learnChats = it; prefs.learnFromChats = it }
            InfoRow("What it knows", learned) {
                TextButton(onClick = {
                    assistant.forgetLearned()
                    learned = assistant.learnedSummary()
                }) { Text("Forget") }
            }
        }

        Section("AI Brain") {
            BrainRows(context)
        }

        Section("Security") {
            var lockOn by remember { mutableStateOf(prefs.appLock) }
            var lockNote by remember { mutableStateOf("") }
            SwitchRow(
                "App lock",
                "Fingerprint, face ya phone PIN se hi app khulega (1 minute ke baad dobara). Voice se kaam karna isse nahi rukta; locked phone par pehle se sirf safe kaam chalte hain.",
                lockOn,
            ) { want ->
                if (want && !context.getSystemService(android.app.KeyguardManager::class.java).isDeviceSecure) {
                    lockNote = "Pehle phone me screen lock (PIN, pattern ya fingerprint) lagao."
                } else { lockNote = ""; lockOn = want; prefs.appLock = want }
            }
            if (lockNote.isNotEmpty()) Text(lockNote, style = MaterialTheme.typography.bodySmall)
            var stopped by remember { mutableStateOf(app.shilex.android.security.EmergencyStop.frozen(context)) }
            InfoRow(
                if (stopped) "Emergency stop ON" else "Emergency stop",
                if (stopped) "Sab kaam band hain. Resume dabane tak koi action nahi chalega." else "Missions cancel, baat-cheet band, aur har action block jab tak Resume na dabao.",
            ) {
                if (stopped) {
                    TextButton(onClick = { app.shilex.android.security.EmergencyStop.resume(context); stopped = false }) { Text("Resume") }
                } else {
                    TextButton(onClick = { app.shilex.android.security.EmergencyStop.activate(context); stopped = true }) { Text("STOP") }
                }
            }
        }

        Section("Payment mode") {
            val mode = remember { app.shilex.android.payment.PaymentMode(context) }
            var payOn by remember { mutableStateOf(mode.on) }
            var payNote by remember { mutableStateOf("") }
            SwitchRow(
                "Payment mode",
                "PhonePe jaise apps screen-reading aur floating apps se warning dete hain. On karne par orb aur screen control band ho jate hain. Payment ke baad off karo. Screen control dobara aapko Accessibility me on karna hota hai.",
                payOn,
            ) {
                payOn = it
                payNote = if (it) mode.enable() else mode.disable().let { (text, open) ->
                    if (open) context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    text
                }
            }
            if (payNote.isNotBlank()) Text(payNote, style = MaterialTheme.typography.bodySmall)
        }

        Section("Permissions") {
            ControlCard(Modifier.padding(vertical = 8.dp), showWhenOn = true)
            InfoRow("Background running", if (batteryExempt) "Allowed. The phone won't stop the wake word." else "The phone may stop the wake word to save battery. Allow ${Branding.ASSISTANT_NAME} under Battery → Unrestricted.") {
                TextButton(onClick = { open(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS) }) { Text("Open") }
            }
        }

        Section("Privacy") {
            InfoRow(
                "What leaves the phone",
                "The wake word, local commands and voice navigation stay on this phone. Gemini gets only requests the phone can't handle: " +
                    "then your voice (or typed words), and the screen only when you ask about it, go to Google's Gemini API with your own key. " +
                    "Nothing is recorded. The diagnostic log keeps timings and states, never your words.",
            )
            InfoRow("Standby", "Between requests only the wake word runs; Gemini is disconnected.")
            var chatOn by remember { mutableStateOf(prefs.chatMemory) }
            val chats = remember { ChatMemory.get(context) }
            var chatLines by remember { mutableStateOf(chats.count()) }
            LifecycleResumeEffect(Unit) {
                chatLines = chats.count()
                onPauseOrDispose { }
            }
            SwitchRow(
                "Remember our chats",
                "${Branding.ASSISTANT_NAME} keeps what you both said (kept on this phone, $chatLines line(s)) and gives the recent part to Gemini " +
                    "at the start of each chat, so a new chat carries on where the last one stopped. Not kept while the phone is locked.",
                chatOn,
            ) { on ->
                chatOn = on
                prefs.chatMemory = on
            }
            if (chatLines > 0) {
                InfoRow("Past chats", "Delete the saved conversation from this phone.") {
                    TextButton(onClick = { chats.clear().also { chatLines = 0 } }) { Text("Forget chats") }
                }
            }
            val profile = remember { app.shilex.android.memory.ProfileStore.get(context) }
            var facts by remember { mutableStateOf(profile.facts()) }
            LifecycleResumeEffect(Unit) {
                facts = profile.facts()
                onPauseOrDispose { }
            }
            InfoRow(
                "What ${Branding.ASSISTANT_NAME} knows about you",
                if (facts.isEmpty()) "Nothing yet. Tell it about yourself (\"my name is ...\") and it remembers for every chat."
                else facts.joinToString("\n") { "• $it" },
            ) {
                if (facts.isNotEmpty()) TextButton(onClick = { profile.remove("all"); facts = emptyList() }) { Text("Forget all") }
            }
            val memory = remember { MemoryStore(context) }
            var notes by remember { mutableStateOf(memory.notes().size) }
            LifecycleResumeEffect(Unit) {
                notes = memory.notes().size
                onPauseOrDispose { }
            }
            InfoRow(
                "What ${Branding.ASSISTANT_NAME} remembers",
                "$notes note(s) you asked it to remember, kept on this phone only. Gemini sees one only when you ask about it.",
            ) {
                if (notes > 0) TextButton(onClick = { memory.clearNotes().also { notes = 0 } }) { Text("Forget all") }
            }
        }

        PassSection(assistant)

        Section("About") {
            InfoRow(Branding.ASSISTANT_NAME, "Version ${versionName(context)}")
            if (BuildConfig.SELF_UPDATE) UpdateRow()
        }
        SupportSection()
        Spacer(Modifier.height(8.dp))
    }
}

/** Gemini's female-sounding live voices, warmest first. */
private val VOICES = listOf(
    "Aoede", "Kore", "Leda", "Zephyr", "Despina", "Autonoe", "Callirrhoe", "Achernar", "Sulafat", "Vindemiatrix",
    "Gacrux", "Pulcherrima", "Laomedeia", "Erinome",
)

private fun engineText(engine: String?) = when (engine) {
    "on-device" -> "The phone's on-device recogniser. No internet needed."
    "offline" -> "Offline model on this phone (Vosk). No internet needed; best with English words."
    "network" -> "The phone's speech service (usually Google). Needs internet."
    else -> "Nothing local is available, so Gemini hears every request."
}

private fun versionName(context: android.content.Context): String =
    runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "?"


private val VOICE_LINES = listOf(
    "Hello Jarvis, aaj mausam kaisa hai? Kal subah meeting kitne baje hai?",
    "Mere liye ek reminder lagao, aur batao aaj ka din kaisa rahega.",
    "Ek, do, teen, chaar, paanch. Mera naam aur meri aawaz yaad rakho.",
)

@Composable
private fun MyVoiceRows(context: android.content.Context, prefs: AppSettings) {
    var saved by remember { mutableStateOf(prefs.voicePrint != null) }
    var only by remember { mutableStateOf(prefs.onlyMyVoice) }
    var note by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()

    fun record() {
        busy = true
        note = "Bol rahe raho, 12 second... " + VOICE_LINES.joinToString(" ")
        val pcm = java.io.ByteArrayOutputStream()
        val mic = app.shilex.android.audio.MicRecorder { synchronized(pcm) { pcm.write(it) } }
        if (!mic.start()) {
            busy = false
            note = "Mic busy hai. Jarvis ko band karke dobara try karo."
            return
        }
        scope.launch {
            kotlinx.coroutines.delay(12_000)
            mic.stop()
            val bytes = synchronized(pcm) { pcm.toByteArray() }
            val shorts = ShortArray(bytes.size / 2) { ((bytes[2 * it].toInt() and 0xFF) or (bytes[2 * it + 1].toInt() shl 8)).toShort() }
            val profile = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                app.shilex.android.voiceprint.VoicePrint.enroll(shorts)
            }
            busy = false
            if (profile == null) {
                note = "Aawaz saaf nahi mili. Phone ke paas, thoda zor se bolke dobara try karo."
            } else {
                prefs.voicePrint = profile.encode()
                saved = true
                note = "Aapki voice save ho gayi (sirf numbers, audio nahi)."
            }
        }
    }

    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) record() else note = "Mic ki permission chahiye."
    }
    InfoRow(
        "Meri voice yaad karo",
        if (saved) "Voice save hai. Dobara record karke badal sakte ho." else "12 second bolna hai. Sirf numbers phone me rehte hain, audio save ya upload nahi hota.",
    ) {
        TextButton(enabled = !busy, onClick = {
            if (androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.RECORD_AUDIO) ==
                android.content.pm.PackageManager.PERMISSION_GRANTED
            ) record() else ask.launch(android.Manifest.permission.RECORD_AUDIO)
        }) { Text(if (busy) "Sun raha hoon" else "Record") }
    }
    if (note.isNotBlank()) Text(note, style = MaterialTheme.typography.bodySmall)
    InfoRow("Sirf meri voice", if (saved) "On rakhoge to doosre log bolenge to Jarvis nahi sunega. Ye pakka lock nahi hai." else "Pehle apni voice record karo.") {
        androidx.compose.material3.Switch(checked = only && saved, enabled = saved, onCheckedChange = { only = it; prefs.onlyMyVoice = it })
    }
    if (saved) {
        InfoRow("Meri voice hatao", "Saved voice-print delete ho jayega.") {
            TextButton(onClick = { prefs.voicePrint = null; prefs.onlyMyVoice = false; saved = false; only = false; note = "" }) { Text("Delete") }
        }
    }
}


@Composable
private fun ElevenRows(context: android.content.Context, prefs: AppSettings) {
    val vault = remember { app.shilex.android.data.KeyVault(context) }
    var hasKey by remember { mutableStateOf(vault.read(app.shilex.android.data.KeyVault.ELEVEN_KEY) != null) }
    var typed by remember { mutableStateOf("") }
    var on by remember { mutableStateOf(prefs.elevenOn) }
    var voiceName by remember { mutableStateOf(prefs.elevenVoiceName) }
    var voices by remember { mutableStateOf(emptyList<app.shilex.android.elevenlabs.ElevenRules.Voice>()) }
    var note by remember { mutableStateOf("") }
    val scope = androidx.compose.runtime.rememberCoroutineScope()

    fun problem(e: Throwable) = if (e is app.shilex.android.elevenlabs.ElevenLabs.Failed) e.message.orEmpty() else "Internet ya ElevenLabs me dikkat. Dobara try karo."

    if (!hasKey) {
        InfoRow("ElevenLabs key", "elevenlabs.io pe account banao, Profile → API keys se key lo aur yahan paste karo. Ye sirf is phone me encrypted rehti hai.")
        androidx.compose.material3.OutlinedTextField(
            value = typed, onValueChange = { typed = it.trim() }, singleLine = true,
            label = { Text("ElevenLabs API key") },
            visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
            modifier = Modifier.fillMaxWidth(),
        )
        TextButton(enabled = typed.length > 10, onClick = {
            note = "Check kar raha hoon..."
            scope.launch {
                runCatching {
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { app.shilex.android.elevenlabs.ElevenLabs.voices(typed) }
                }.onSuccess { list ->
                    vault.write(app.shilex.android.data.KeyVault.ELEVEN_KEY, typed)
                    typed = ""
                    hasKey = true
                    voices = list
                    note = if (list.isEmpty()) "Key sahi hai, par koi voice nahi mili." else "Key save ho gayi. Ab voice chuno."
                }.onFailure { note = problem(it) }
            }
        }) { Text("Save key") }
    } else {
        InfoRow("Voice", if (voiceName.isBlank()) "Abhi koi voice nahi chuni. Voices dabao." else voiceName) {
            Row {
                TextButton(onClick = {
                    note = "Voices la raha hoon..."
                    scope.launch {
                        runCatching {
                            val key = vault.read(app.shilex.android.data.KeyVault.ELEVEN_KEY).orEmpty()
                            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { app.shilex.android.elevenlabs.ElevenLabs.voices(key) }
                        }.onSuccess {
                            voices = it
                            note = "${it.size} voices mili. Next se badlo, Hear it se suno."
                        }.onFailure { note = problem(it) }
                    }
                }) { Text("Voices") }
                TextButton(enabled = voices.isNotEmpty(), onClick = {
                    val at = voices.indexOfFirst { it.id == prefs.elevenVoiceId }
                    val next = voices[(at + 1) % voices.size]
                    prefs.elevenVoiceId = next.id
                    prefs.elevenVoiceName = next.name
                    voiceName = next.name
                }) { Text("Next") }
            }
        }
        TextButton(enabled = prefs.elevenVoiceId.isNotBlank(), onClick = {
            note = "Sun lo..."
            scope.launch {
                runCatching {
                    val key = vault.read(app.shilex.android.data.KeyVault.ELEVEN_KEY).orEmpty()
                    val pcm = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        app.shilex.android.elevenlabs.ElevenLabs.speak(key, prefs.elevenVoiceId, VoicePreview.SAMPLE)
                    }
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { app.shilex.android.video.VoicePreview.playPcm(context, pcm, app.shilex.android.elevenlabs.ElevenRules.RATE) }
                }.onSuccess { note = "" }.onFailure { note = problem(it) }
            }
        }) { Text("Hear it") }
        InfoRow("Jarvis isi voice me bole", if (prefs.elevenVoiceId.isBlank()) "Pehle ek voice chuno." else "On rakhoge to Jarvis ke jawab ElevenLabs ki voice me aayenge. Credits kharch hote hain. Dikkat aaye to Gemini wali voice chalegi.") {
            androidx.compose.material3.Switch(checked = on && prefs.elevenVoiceId.isNotBlank(), enabled = prefs.elevenVoiceId.isNotBlank(), onCheckedChange = { on = it; prefs.elevenOn = it })
        }
        TextButton(onClick = { vault.remove(app.shilex.android.data.KeyVault.ELEVEN_KEY); hasKey = false; on = false; prefs.elevenOn = false; note = "" }) { Text("Key hatao") }
    }
    if (note.isNotBlank()) Text(note, style = MaterialTheme.typography.bodySmall)
}


@Composable
private fun BackupRows(context: android.content.Context) {
    val vault = remember { app.shilex.android.data.KeyVault(context) }
    val rules = app.shilex.android.brain.BrainRules
    var preset by remember { mutableStateOf(vault.read(app.shilex.android.data.KeyVault.BACKUP_PRESET) ?: "groq") }
    var has by remember { mutableStateOf(vault.read(app.shilex.android.data.KeyVault.BACKUP_KEY) != null) }
    var typed by remember { mutableStateOf("") }
    InfoRow(
        "Backup AI (optional)",
        if (has) "Saved. Agar Gemini ka limit khatam ho ya wo na chale, posts/scripts likhne ka kaam is provider se hoga." else "Gemini band ho ya limit khatam ho jaye to ye doosra AI kaam sambhal lega. Apni key paste karo.",
    )
    Row(Modifier.horizontalScroll(androidx.compose.foundation.rememberScrollState())) {
        rules.PRESETS.forEach { p ->
            FilterChip(selected = preset == p.id, onClick = { preset = p.id; vault.write(app.shilex.android.data.KeyVault.BACKUP_PRESET, p.id) }, label = { Text(p.label) })
            androidx.compose.foundation.layout.Spacer(Modifier.padding(horizontal = 4.dp))
        }
    }
    if (!has) {
        androidx.compose.material3.OutlinedTextField(
            value = typed, onValueChange = { typed = it.trim() }, singleLine = true, label = { Text("API key") },
            visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth(),
        )
        TextButton(enabled = typed.length > 10, onClick = {
            vault.write(app.shilex.android.data.KeyVault.BACKUP_KEY, typed)
            vault.write(app.shilex.android.data.KeyVault.BACKUP_PRESET, preset)
            typed = ""; has = true
        }) { Text("Save key") }
    } else {
        TextButton(onClick = { vault.remove(app.shilex.android.data.KeyVault.BACKUP_KEY); has = false }) { Text("Key hatao") }
    }
}


@Composable
private fun MissionRows(context: android.content.Context) {
    val runner = remember { app.shilex.android.agent.MissionRunner(context) }
    var missions by remember { mutableStateOf(runner.all().reversed()) }
    var open by remember { mutableStateOf<String?>(null) }
    // Missions work in the background, so look again every few seconds while this screen is open.
    androidx.compose.runtime.LaunchedEffect(Unit) {
        while (true) {
            missions = runner.all().reversed()
            kotlinx.coroutines.delay(4_000)
        }
    }
    if (missions.isEmpty()) {
        InfoRow("Missions", "Abhi koi mission nahi. Jarvis se bolo: \"ek mission shuru karo: YouTube channel ka plan banao\". Wo background me khud kaam karke notification bhejega.")
        return
    }
    missions.forEach { m ->
        InfoRow(m.goal.take(80), app.shilex.android.agent.MissionRules.statusLine(m)) {
            if (m.active) {
                TextButton(onClick = { runner.cancel(m.id); missions = runner.all().reversed() }) { Text("Roko") }
            } else {
                Row {
                    if (m.summary.isNotBlank()) TextButton(onClick = { open = if (open == m.id) null else m.id }) { Text(if (open == m.id) "Chhupao" else "Result") }
                    if (m.state != app.shilex.android.agent.MState.Done) TextButton(onClick = { runner.start(m.goal); missions = runner.all().reversed() }) { Text("Dobara") }
                }
            }
        }
        if (open == m.id) Text(m.summary, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(bottom = 8.dp))
    }
    if (missions.any { !it.active }) {
        TextButton(onClick = { runner.clearFinished(); missions = runner.all().reversed() }) { Text("Purane mission saaf karo") }
    }
}

@Composable
private fun PcRows(context: android.content.Context) {
    val vault = remember { app.shilex.android.data.KeyVault(context) }
    var saved by remember { mutableStateOf(app.shilex.android.pc.PcLink.configured(vault)) }
    var url by remember { mutableStateOf("") }
    var token by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    InfoRow(
        "PC se jodo",
        if (saved) "Jodi hui hai. Jarvis se bolo: PC pe screenshot lo, PC lock karo, PC pe Excel banao."
        else "PC pe veer_telegram_pc.py chalao, wahan `tailscale serve --bg 8766` karo, phir PC ka https address aur token yahan daalo. Phone me bhi Tailscale chahiye.",
    )
    if (!saved) {
        androidx.compose.material3.OutlinedTextField(value = url, onValueChange = { url = it }, singleLine = true, label = { Text("PC address (https://...ts.net)") }, modifier = Modifier.fillMaxWidth())
        androidx.compose.material3.OutlinedTextField(
            value = token, onValueChange = { token = it.trim() }, singleLine = true, label = { Text("Token") },
            visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth(),
        )
        TextButton(enabled = token.length > 10 && url.isNotBlank(), onClick = {
            val clean = app.shilex.android.pc.PcRules.cleanUrl(url)
            if (clean == null) { note = "Address https:// se shuru hona chahiye (Tailscale wala)."; return@TextButton }
            vault.write(app.shilex.android.data.KeyVault.PC_URL, clean)
            vault.write(app.shilex.android.data.KeyVault.PC_TOKEN, token)
            note = "Check kar raha hoon..."
            scope.launch {
                val ok = runCatching { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { app.shilex.android.pc.PcLink.ping(vault) } }.getOrDefault(false)
                if (ok) { saved = true; url = ""; token = ""; note = "PC se jud gaya." }
                else { vault.remove(app.shilex.android.data.KeyVault.PC_URL); vault.remove(app.shilex.android.data.KeyVault.PC_TOKEN); note = "Nahi juda. Address, token, Tailscale aur PC agent check karo." }
            }
        }) { Text("Jodo") }
    } else {
        TextButton(onClick = { vault.remove(app.shilex.android.data.KeyVault.PC_URL); vault.remove(app.shilex.android.data.KeyVault.PC_TOKEN); saved = false; note = "" }) { Text("PC hatao") }
    }
    if (note.isNotBlank()) Text(note, style = MaterialTheme.typography.bodySmall)
}


@Composable
private fun BackupRows2(context: android.content.Context) {
    var pass by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    val health = app.shilex.android.health.Backup
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val bytes = runCatching { context.contentResolver.openInputStream(uri)?.use { it.readBytes() } }.getOrNull()
        val restored = bytes?.let { health.restore(context, it, pass.toCharArray()) }
        note = if (restored == null) "Passphrase galat hai ya ye backup file nahi hai." else "Backup wapas aa gaya ($restored hisse). App band karke dobara kholo."
    }
    InfoRow(
        "Backup aur restore",
        "Notes, knowledge, profile, paisa, lists aur reminders ek encrypted file me. API keys aur tokens kabhi nahi jate. Passphrase yaad rakhna, uske bina file khulti nahi.",
    )
    androidx.compose.material3.OutlinedTextField(
        value = pass, onValueChange = { pass = it }, singleLine = true, label = { Text("Passphrase (8+ akshar)") },
        visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth(),
    )
    Row {
        TextButton(enabled = pass.length >= 8, onClick = {
            note = runCatching { "Saved: Downloads/VEER/" + health.export(context, pass.toCharArray()) }.getOrDefault("Backup nahi ban paya.")
        }) { Text("Backup banao") }
        TextButton(enabled = pass.length >= 8, onClick = { pick.launch(arrayOf("*/*")) }) { Text("Restore karo") }
    }
    if (note.isNotBlank()) Text(note, style = MaterialTheme.typography.bodySmall)
}


@Composable
private fun SyncRows(context: android.content.Context) {
    val vault = remember { app.shilex.android.data.KeyVault(context) }
    val run = app.shilex.android.sync.SyncRunner
    var url by remember { mutableStateOf(vault.read(run.URL).orEmpty()) }
    var token by remember { mutableStateOf(vault.read(run.TOKEN).orEmpty()) }
    var device by remember { mutableStateOf(vault.read(run.DEVICE) ?: "phone") }
    var account by remember { mutableStateOf(vault.read(run.ACCOUNT) ?: "me") }
    var pass by remember { mutableStateOf(vault.read(run.PASS).orEmpty()) }
    var note by remember { mutableStateOf(run.status(context)) }
    var busy by remember { mutableStateOf(false) }
    var confirmRestore by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    InfoRow(
        "Apna sync server (optional)",
        "Notes, knowledge, profile aur routines phone, PC aur cloud me barabar rehte hain. Server aapka apna hota hai; data passphrase se encrypt hoke jata hai, server sirf band dabba dekhta hai. Internet na ho to phone aur PC apne aap chalte hain; sirf cloud wale kaam rukte hain.",
    )
    @Composable fun field(value: String, label: String, secret: Boolean = false, set: (String) -> Unit) = androidx.compose.material3.OutlinedTextField(
        value = value, onValueChange = { set(it.trim()) }, singleLine = true, label = { Text(label) }, modifier = Modifier.fillMaxWidth(),
        visualTransformation = if (secret) androidx.compose.ui.text.input.PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
    )
    field(url, "Server URL (https://...)") { url = it }
    field(token, "Device token", secret = true) { token = it }
    field(device, "Is phone ka naam (letters/numbers)") { device = it }
    field(account, "Account naam (sab devices par same)") { account = it }
    field(pass, "Sync passphrase (sab devices par same, 8+)", secret = true) { pass = it }
    Row {
        TextButton(enabled = !busy && url.isNotBlank() && token.isNotBlank() && pass.length >= 8 && run.DEVICE_NAME.matches(device), onClick = {
            if (app.shilex.android.brain.local.LocalRules.cleanUrl(url, cloud = false) == null) { note = "Server URL sahi nahi hai."; return@TextButton }
            vault.write(run.URL, url); vault.write(run.TOKEN, token); vault.write(run.DEVICE, device); vault.write(run.ACCOUNT, account.ifBlank { "me" }); vault.write(run.PASS, pass)
            busy = true; note = "Sync chal raha hai..."
            scope.launch { note = withContext(kotlinx.coroutines.Dispatchers.IO) { run.syncNow(context) }; busy = false }
        }) { Text("Save aur sync karo") }
        TextButton(enabled = !busy, onClick = {
            vault.remove(run.URL); vault.remove(run.TOKEN); vault.remove(run.PASS); note = "Sync band. Phone ka data phone par hi hai."
        }) { Text("Sync band karo") }
    }
    Row {
        TextButton(enabled = !busy && run.configured(vault), onClick = {
            busy = true; scope.launch { note = withContext(kotlinx.coroutines.Dispatchers.IO) { run.uploadBackup(context) }; busy = false }
        }) { Text("Cloud backup") }
        TextButton(enabled = !busy && run.configured(vault), onClick = { confirmRestore = true }) { Text("Cloud se restore") }
    }
    if (confirmRestore) androidx.compose.material3.AlertDialog(
        onDismissRequest = { confirmRestore = false },
        title = { Text("Cloud backup se restore?") },
        text = { Text("Phone ka abhi ka personal data cloud backup se badal jayega.") },
        confirmButton = { TextButton(onClick = {
            confirmRestore = false; busy = true
            scope.launch { note = withContext(kotlinx.coroutines.Dispatchers.IO) { run.restoreBackup(context) }; busy = false }
        }) { Text("Haan, restore karo") } },
        dismissButton = { TextButton(onClick = { confirmRestore = false }) { Text("Nahi") } },
    )
    Text(note, style = MaterialTheme.typography.bodySmall)
}


@Composable
private fun HealthRows(context: android.content.Context) {
    var note by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    InfoRow(
        "VEER ki apni sehat",
        "Memory, crash, services, servers, backup aur safety boundary jaanchta hai. VEER apni security, permissions ya keys kamzor nahi kar sakta: neeche ke do restore/accept buttons sirf aap dabate ho.",
    )
    Row {
        TextButton(enabled = !busy, onClick = {
            busy = true; note = "Jaanch chal rahi hai..."
            scope.launch { note = withContext(kotlinx.coroutines.Dispatchers.IO) { app.shilex.android.selfhealth.HealthRunner.deep(context).text() }; busy = false }
        }) { Text("Health check") }
        TextButton(enabled = !busy, onClick = {
            busy = true
            scope.launch { note = withContext(kotlinx.coroutines.Dispatchers.IO) { app.shilex.android.selfhealth.HealthRunner.repair(context) }; busy = false }
        }) { Text("Safe repair") }
    }
    Row {
        TextButton(enabled = !busy, onClick = { confirm = "restore" }) { Text("Update se pehle ka data wapas") }
        TextButton(enabled = !busy, onClick = { confirm = "baseline" }) { Text("Safety baseline accept") }
    }
    if (confirm.isNotEmpty()) androidx.compose.material3.AlertDialog(
        onDismissRequest = { confirm = "" },
        title = { Text(if (confirm == "restore") "Pehle ka data wapas laayein?" else "Naya safety baseline?") },
        text = { Text(if (confirm == "restore") "Update se pehle ka personal data (notes, profile, lists...) wapas aayega; abhi ka data badal jayega." else "Abhi ki security settings ko theek maana jayega. Sirf tab dabao jab badlav aapne khud kiya ho.") },
        confirmButton = { TextButton(onClick = {
            val what = confirm; confirm = ""; busy = true
            scope.launch {
                note = withContext(kotlinx.coroutines.Dispatchers.IO) {
                    if (what == "restore") app.shilex.android.selfhealth.SnapshotStore(context).restore()?.let { "$it groups of data restored." } ?: "No readable snapshot."
                    else { app.shilex.android.selfhealth.BoundaryStore(context).setBaseline(app.shilex.android.selfhealth.HealthRunner.snapshot(context)); app.shilex.android.security.AuditLog.event(context, "boundary_baseline_accepted"); "New baseline saved." }
                }
                busy = false
            }
        }) { Text("Haan") } },
        dismissButton = { TextButton(onClick = { confirm = "" }) { Text("Nahi") } },
    )
    if (note.isNotEmpty()) Text(note, style = MaterialTheme.typography.bodySmall)
}
