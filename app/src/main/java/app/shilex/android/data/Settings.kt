package app.shilex.android.data

import android.content.Context
import android.content.SharedPreferences
import app.shilex.android.assistant.Languages

/** Plain preferences (no secrets). Defaults match the desktop app. */
class Settings(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE).also { LiveModels.attach(context) }

    /** The newest live-voice model the key can use ([LiveModels]), unless one was set by hand. */
    var model: String
        get() = prefs.getString("model", null)?.takeIf { it != DEFAULT_MODEL } ?: LiveModels.current()
        set(value) = prefs.edit().putString("model", value).apply()

    var voice: String
        // Aoede: a warm, breezy female Gemini voice. "Puck" was the old male default; it is
        // replaced unless the user picked another voice themselves.
        get() = prefs.getString("voice", DEFAULT_VOICE)?.takeUnless { it == "Puck" } ?: DEFAULT_VOICE
        set(value) = prefs.edit().putString("voice", value).apply()

    /** "auto", "hinglish" or a language code (assistant/Languages), as on desktop. Old values
     *  "english"/"hindi" read as "en"/"hi"; unknown ones as "auto". */
    var replyLanguage: String
        get() = Languages.normalize(prefs.getString("reply_language", Languages.AUTO))
        set(value) = prefs.edit().putString("reply_language", Languages.normalize(value)).apply()

    /** Mute the mic while the assistant speaks, unless headphones are in use. */
    var halfDuplex: Boolean
        get() = prefs.getBoolean("half_duplex", true)
        set(value) = prefs.edit().putBoolean("half_duplex", value).apply()

    /** Talk over a reply on the loudspeaker (audio/TalkOver, with the echo canceller). */
    var talkOver: Boolean
        get() = prefs.getBoolean("talk_over", true)
        set(value) = prefs.edit().putBoolean("talk_over", value).apply()

    /** Wave over the proximity sensor to cut a reply off (audio/WaveStop). */
    var waveToStop: Boolean
        get() = prefs.getBoolean("wave_to_stop", true)
        set(value) = prefs.edit().putBoolean("wave_to_stop", value).apply()

    /** Listen on the phone for the wake phrase between sessions (debug builds only for now). */
    var wakeWord: Boolean
        get() = prefs.getBoolean("wake_word", false)
        set(value) = prefs.edit().putBoolean("wake_word", value).apply()

    /**
     * Hands-free mode (opt-in): the wake word stays on in every app, phone navigation by voice
     * ("show numbers", "go back") runs on the phone, and listening comes back after each command.
     */
    var handsFree: Boolean
        get() = prefs.getBoolean("hands_free", false)
        set(value) = prefs.edit().putBoolean("hands_free", value).apply()

    /** Usage statistics: null = not asked yet (off), then the user's answer. Never content. */
    var analyticsConsent: Boolean?
        get() = if (prefs.contains("analytics_consent")) prefs.getBoolean("analytics_consent", false) else null
        set(value) = prefs.edit().apply { if (value == null) remove("analytics_consent") else putBoolean("analytics_consent", value) }.apply()

    /** After the wake word, simple commands run on the phone (no Gemini) when it can hear them. */
    var localCommands: Boolean
        get() = prefs.getBoolean("local_commands", true)
        set(value) = prefs.edit().putBoolean("local_commands", value).apply()

    /**
     * Let local commands use the phone's network speech service when it has no on-device one.
     * Off by default: that service sends the audio to its provider (usually Google).
     */
    var networkSpeech: Boolean
        get() = prefs.getBoolean("network_speech", false)
        set(value) = prefs.edit().putBoolean("network_speech", value).apply()

    /** Learn on the phone how this user uses JARVIS (learn/Habits). */
    /** Opt-in spoken notification briefings ([app.shilex.android.notify.Briefer]). */
    var briefingOn: Boolean
        get() = prefs.getBoolean("briefing_on", false)
        set(value) = prefs.edit().putBoolean("briefing_on", value).apply()

    /** Apps the briefing may read (package names); empty until the user chooses. */
    var briefingApps: Set<String>
        get() = prefs.getStringSet("briefing_apps", emptySet()).orEmpty().toSet()
        set(value) = prefs.edit().putStringSet("briefing_apps", value).apply()

    /** Apps the briefing reads first. */
    var briefingPriority: Set<String>
        get() = prefs.getStringSet("briefing_priority", emptySet()).orEmpty().toSet()
        set(value) = prefs.edit().putStringSet("briefing_priority", value).apply()

    /** Opt-in "Learn my routines": count the user's own successful commands to offer routines. */
    var routinesLearning: Boolean
        get() = prefs.getBoolean("routines_learning", false)
        set(value) = prefs.edit().putBoolean("routines_learning", value).apply()

    /** Approved routines and taught phrases are used (they stay saved when off). */
    var routinesOn: Boolean
        get() = prefs.getBoolean("routines_on", true)
        set(value) = prefs.edit().putBoolean("routines_on", value).apply()

    /** Seconds JARVIS waits for the next command after "Hey Jarvis" (0 = until told to stop). */
    var listenSeconds: Int
        get() = prefs.getInt("listen_seconds", app.shilex.android.local.ListenWindow.DEFAULT_SECONDS)
        set(value) = prefs.edit().putInt("listen_seconds", value).apply()

    /** "Hey Jarvis" works on a locked phone, for safe requests and confirmed calls ([LockedUse]). */
    var lockScreenUse: Boolean
        get() = prefs.getBoolean("lock_screen_use", true)
        set(value) = prefs.edit().putBoolean("lock_screen_use", value).apply()

    var learning: Boolean
        get() = prefs.getBoolean("learning", true)
        set(value) = prefs.edit().putBoolean("learning", value).apply()

    /** The first-run setup was finished (or skipped) once. */
    var onboarded: Boolean
        get() = prefs.getBoolean("onboarded", false)
        set(value) = prefs.edit().putBoolean("onboarded", value).apply()

    /** Keeping past chats on the phone and giving Gemini the recent ones at the start of each session. */
    var chatMemory: Boolean
        get() = prefs.getBoolean("chat_memory", true)
        set(value) = prefs.edit().putBoolean("chat_memory", value).apply()

    /** After a chat, pick lasting facts from what the user said and add them to their profile (off by default). */
    var learnFromChats: Boolean
        get() = prefs.getBoolean("learn_from_chats", false)
        set(value) = prefs.edit().putBoolean("learn_from_chats", value).apply()

    /** Ask for fingerprint, face or PIN when the app opens. */
    var appLock: Boolean
        get() = prefs.getBoolean("app_lock", false)
        set(value) = prefs.edit().putBoolean("app_lock", value).apply()

    /** Speak with the user's ElevenLabs voice instead of Gemini's. */
    var elevenOn: Boolean
        get() = prefs.getBoolean("eleven_on", false)
        set(value) = prefs.edit().putBoolean("eleven_on", value).apply()

    var elevenVoiceId: String
        get() = prefs.getString("eleven_voice_id", "") ?: ""
        set(value) = prefs.edit().putString("eleven_voice_id", value).apply()

    var elevenVoiceName: String
        get() = prefs.getString("eleven_voice_name", "") ?: ""
        set(value) = prefs.edit().putString("eleven_voice_name", value).apply()

    /** The owner's voice-print (numbers only, never audio), kept on this phone. */
    var voicePrint: String?
        get() = prefs.getString("voice_print", null)
        set(value) = prefs.edit().putString("voice_print", value).apply()

    /** When on, only the owner's voice is passed on to Gemini. */
    var onlyMyVoice: Boolean
        get() = prefs.getBoolean("only_my_voice", false)
        set(value) = prefs.edit().putBoolean("only_my_voice", value).apply()

    /** The floating orb over other apps (needs "Display over other apps"). */
    var floatingOrb: Boolean
        get() = prefs.getBoolean("floating_orb", false)
        set(value) = prefs.edit().putBoolean("floating_orb", value).apply()

    /** Where the user last left the floating orb, in screen pixels; -1 = not moved yet. */
    var orbX: Int
        get() = prefs.getInt("orb_x", -1)
        set(value) = prefs.edit().putInt("orb_x", value).apply()

    var orbY: Int
        get() = prefs.getInt("orb_y", -1)
        set(value) = prefs.edit().putInt("orb_y", value).apply()

    /** The last city asked about; weather questions without a city use it. */
    var homeCity: String
        get() = prefs.getString("home_city", "") ?: ""
        set(value) = prefs.edit().putString("home_city", value).apply()

    /** Calls [onChange] after any setting changes, from any screen or the notification. */
    fun watch(onChange: () -> Unit): SharedPreferences.OnSharedPreferenceChangeListener =
        SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> onChange() }
            .also(prefs::registerOnSharedPreferenceChangeListener)

    fun unwatch(listener: SharedPreferences.OnSharedPreferenceChangeListener) =
        prefs.unregisterOnSharedPreferenceChangeListener(listener)

    val speechLanguages: List<String> = listOf("en-IN", "hi-IN")

    companion object {
        const val DEFAULT_VOICE = "Aoede"
        const val DEFAULT_MODEL = "gemini-3.1-flash-live-preview"
    }
}
