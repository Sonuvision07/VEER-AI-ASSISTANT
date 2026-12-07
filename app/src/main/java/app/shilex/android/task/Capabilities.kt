package app.shilex.android.task

/** How much harm a wrong action could do. Decides what needs the user's own confirmation. */
enum class Risk { Low, Medium, High, Financial }

/** Who finishes the job: the phone by itself, or the user in another app (Send, Pay…). */
enum class Finish { Phone, User }

/**
 * One thing the assistant may do. The model can only call tools listed here; anything else
 * is refused, so it can't invent actions or permissions.
 */
data class Capability(
    val tool: String,
    val title: String,
    val risk: Risk,
    val finish: Finish = Finish.Phone,
    /** For [Finish.User]: what the user still has to do. */
    val handover: String = "",
)

object Capabilities {
    private val all = listOf(
        Capability("open_app", "Open an app", Risk.Low),
        Capability("set_alarm", "Set an alarm", Risk.Low),
        Capability("set_timer", "Start a timer", Risk.Low),
        Capability("reminder_set", "Set a reminder", Risk.Low),
        Capability("reminders_list", "List reminders", Risk.Low),
        Capability("reminder_cancel", "Cancel a reminder", Risk.Medium),
        Capability("play_video", "Play a video on YouTube", Risk.Low),
        Capability("play_song", "Play a song", Risk.Low),
        Capability("media_control", "Control music", Risk.Low),
        Capability("device_control", "Phone controls", Risk.Low),
        Capability("get_current_datetime", "Check the time", Risk.Low),
        Capability("get_weather", "Check the weather", Risk.Low),
        Capability("open_web_search", "Search the web", Risk.Low),
        Capability("ui_read", "Read the screen", Risk.Medium),
        Capability("notifications_check", "Check notifications", Risk.Medium),
        Capability("watch_messages", "Watch messages", Risk.Low),
        Capability("reply_prepare", "Prepare a reply", Risk.Low),
        Capability("reply_send", "Send a reply", Risk.High),
        Capability("remember", "Remember", Risk.Low),
        Capability("recall", "Look up a note", Risk.Low),
        Capability("save_knowledge", "Save to the knowledge base", Risk.Low),
        Capability("forget", "Forget a note", Risk.Medium),
        Capability("routine_save", "Save a routine", Risk.Low),
        Capability("routine_run", "Run a routine", Risk.Low),
        Capability("calendar_list", "Check calendar", Risk.Medium),
        Capability("calendar_add", "Add to calendar", Risk.Medium, Finish.User, "Check the event, then tap Save in Calendar."),
        Capability("calendar_change", "Change an event", Risk.Medium, Finish.User, "Check the change, then tap Save in Calendar."),
        Capability("ui_click", "Tap on screen", Risk.Medium),
        Capability("ui_tap_seen", "Tap by sight", Risk.Medium),
        Capability("ui_type", "Type on screen", Risk.Medium),
        Capability("ui_scroll", "Scroll", Risk.Low),
        Capability("ui_key", "Press a key", Risk.Low),
        Capability("hand_to_user", "Your turn", Risk.Low),
        Capability("call_contact", "Call", Risk.High, Finish.User, "Tap Call in the dialer."),
        Capability("whatsapp_send", "WhatsApp message", Risk.High, Finish.User, "Check the message, then tap Send in WhatsApp."),
        Capability("email_compose", "Email", Risk.High, Finish.User, "Check the email, then tap Send in the email app."),
        Capability("profile_add", "Remember about you", Risk.Low),
        Capability("profile_remove", "Forget about you", Risk.Low),
        Capability("lists", "Lists", Risk.Low),
        Capability("read_page", "Read a web page", Risk.Medium),
        Capability("web_search", "Search the web", Risk.Medium),
        Capability("update_memory", "Update memory", Risk.Medium),
        Capability("search_chats", "Search old chats", Risk.Medium),
        Capability("memory_project", "Memory project", Risk.Low),
        Capability("learn_lesson", "Learn how to work", Risk.Medium),
        Capability("verify_fact", "Check a fact", Risk.Medium),
        Capability("think_hard", "Think hard", Risk.Medium),
        Capability("deep_research", "Deep research", Risk.Medium),
        Capability("payment_mode", "Payment mode", Risk.Low),
        Capability("self_check", "Check the assistant itself", Risk.Low),
        Capability("business_insights", "Business insights", Risk.Low),
        Capability("creator_pack", "Content ideas", Risk.Medium),
        Capability("research_report", "Research report", Risk.Medium),
        Capability("camera_look", "Look through the camera", Risk.Medium),
        Capability("pc_command", "Control the PC", Risk.Medium),
        Capability("mission_start", "Start a background mission", Risk.Medium),
        Capability("mission_status", "Check missions", Risk.Low),
        Capability("mission_cancel", "Stop a mission", Risk.Low),
        Capability("meeting_notes", "Meeting notes", Risk.Low),
        Capability("market_report", "Market report", Risk.Low),
        Capability("market_daily_set", "Morning market report", Risk.Low),
        Capability("telegram_status", "Telegram status", Risk.Low),
        Capability("telegram_queue_add", "Queue a Telegram post", Risk.Medium),
        Capability("telegram_post", "Post to Telegram", Risk.High),
        Capability("telegram_write_posts", "Write Telegram posts", Risk.Medium),
        Capability("telegram_relay", "Copy posts to Telegram", Risk.Medium),
        Capability("money_add", "Note income or expense", Risk.Medium),
        Capability("money_report", "Income report", Risk.Medium),
        Capability("money_undo", "Remove last money entry", Risk.Medium),
        Capability("client_set", "Save a client", Risk.Medium),
        Capability("client_list", "Client list", Risk.Medium),
        Capability("client_followup", "Client follow-up reminder", Risk.Low),
        Capability("app_create", "Write a new app", Risk.High),
        Capability("app_change", "Change an app", Risk.High),
        Capability("app_status", "App build status", Risk.Medium),
        Capability("app_list", "List my apps", Risk.Low),
        Capability("video_edit", "Edit a video", Risk.Medium),
        Capability("scam_check", "Check a message for scams", Risk.Low),
        Capability("security_check", "Phone safety check-up", Risk.Medium),
        Capability("short_make", "Make a Short video", Risk.Medium),
        Capability("day_brief", "Today's summary", Risk.Medium),
        Capability("briefing_daily_set", "Morning briefing", Risk.Low),
        Capability("calculate", "Calculate", Risk.Low),
        Capability("open_settings_panel", "Open a settings panel", Risk.Low),
        Capability("look_at_photo", "Look at a photo", Risk.Medium),
        Capability("find_photos", "Find a photo", Risk.Medium),
        Capability("live_camera", "Live camera", Risk.Medium),
        Capability("create_image", "Make a picture", Risk.Low),
        Capability("share_image", "Send a picture", Risk.High, Finish.User, "Check the picture, then tap Send in WhatsApp."),
        Capability("sms_send", "Text message", Risk.High, Finish.User, "Check the message, then tap Send in Messages."),
        Capability(
            "book_tickets", "Book tickets", Risk.Financial, Finish.User,
            "Check the show, seats and total, then pay in the booking app yourself. Nothing is booked until it confirms.",
        ),
    ).associateBy { it.tool }

    fun of(tool: String): Capability? = all[tool]

    val tools: Set<String> get() = all.keys
}
