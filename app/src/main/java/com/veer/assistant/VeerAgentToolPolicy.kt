package com.veer.assistant

/**
 * Trusted policy for the first Android agent tool.
 *
 * The model may request only a named app action; it cannot provide a package
 * name, URL, Intent action, or arbitrary command. Execution remains separate
 * and must still pass through the user-facing approval flow.
 */
internal object VeerAgentToolPolicy {
    const val ANDROID_LAUNCH_APP = "android.launch_app"
    const val WEB_SEARCH = "web.search"
    const val WEB_SEARCH = "web.search"
    private const val APP_ARGUMENT = "app"

    private val allowedApps = setOf(
        "settings", "youtube", "music", "browser", "calculator", "camera",
        "maps", "dialer", "instagram", "facebook", "whatsapp", "x",
        "telegram", "youtube_studio", "gmail"
    )

    fun supports(name: String): Boolean = name == ANDROID_LAUNCH_APP || name == WEB_SEARCH

    /** Stable allowlist exposed to model-schema builders; callers cannot mutate it. */
    fun allowedAppIds(): List<String> = allowedApps.sorted()

    fun riskFor(name: String): AgentRisk? = when (name) {
        ANDROID_LAUNCH_APP -> AgentRisk.DEVICE_CHANGE
        WEB_SEARCH -> AgentRisk.READ_ONLY
        else -> null
    }

    /**
     * Validates the full model request against a closed schema.
     * A matching risk label alone is never sufficient.
     */
    fun isValid(call: AgentToolCall): Boolean {
        if (call.name == WEB_SEARCH) {
            if (call.risk != AgentRisk.READ_ONLY || call.arguments.keys != setOf("query")) return false
            val query = call.arguments["query"] ?: return false
            return query.isNotBlank() && query.length <= 500 && query.none { it.isISOControl() }
        }
        if (call.name != ANDROID_LAUNCH_APP) return false
        if (call.risk != AgentRisk.DEVICE_CHANGE) return false
        if (call.arguments.keys != setOf(APP_ARGUMENT)) return false
        val app = call.arguments[APP_ARGUMENT] ?: return false
        return app in allowedApps
    }

    /**
     * Converts a validated agent call into the existing app-action identifier.
     * Null means reject; callers must not execute or show approval for it.
     */
    fun toPendingAppAction(call: AgentToolCall): String? =
        if (call.name == ANDROID_LAUNCH_APP && isValid(call)) call.arguments[APP_ARGUMENT] else null

    /** Returns a bounded read-only query, or null when the model request is invalid. */
    fun toWebSearchQuery(call: AgentToolCall): String? =
        if (call.name == WEB_SEARCH && isValid(call)) call.arguments["query"] else null
}
