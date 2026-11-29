package com.veer.assistant

/**
 * Production adapter for VEER's Android and read-only web-search tools.
 *
 * App launch remains approval-gated by VeerAgentBrain and independently
 * revalidated here. Web search is read-only, bounded, and uses VEER's existing
 * authenticated cloud research client through the injected callback.
 */
internal class VeerAndroidAppToolExecutor(
    private val outcomeVerifier: (AgentToolCall, String) -> AgentToolOutcome = { _, _ ->
        AgentToolOutcome.uncertain("No independent Android postcondition verifier is configured.")
    },
    private val webSearch: (String) -> String = {
        "VEER Web Search is not configured. Set the VEER Cloud URL and API token in Settings."
    },
    private val dispatchApprovedAction: (String) -> String
) : AgentToolExecutor {
    override fun supports(name: String): Boolean =
        VeerAgentToolPolicy.supports(name)

    override fun riskFor(name: String): AgentRisk? =
        VeerAgentToolPolicy.riskFor(name)

    override fun execute(call: AgentToolCall): String {
        return when (call.name) {
            VeerAgentToolPolicy.WEB_SEARCH -> {
                val query = VeerAgentToolPolicy.toWebSearchQuery(call)
                    ?: throw SecurityException("VEER blocked an invalid web search request.")
                webSearch(query).take(4_000)
            }
            VeerAgentToolPolicy.ANDROID_LAUNCH_APP -> {
                val action = VeerAgentToolPolicy.toPendingAppAction(call)
                    ?: throw SecurityException("VEER blocked an invalid Android app action.")
                dispatchApprovedAction(action)
            }
            else -> throw SecurityException("VEER blocked an unsupported tool.")
        }
    }

    override fun verifyOutcome(call: AgentToolCall, dispatchResult: String): AgentToolOutcome =
        outcomeVerifier(call, dispatchResult)
}
