package com.veer.assistant

/**
 * Composition root for VEER's Android agent runtime.
 * Gemini, OpenAI, Claude, Meta Muse, Llama and Grok use independent structured adapters and API-key providers;
 * the brain decides fallback only among adapters that report availability.
 */
internal class VeerAndroidAgentRuntime(
    apiKeyProvider: () -> String?,
    dispatchApprovedAction: (String) -> String,
    outcomeVerifier: (AgentToolCall, String) -> AgentToolOutcome = { _, _ ->
        AgentToolOutcome.uncertain("Android launch dispatch is not independently observable.")
    },
    openAiApiKeyProvider: () -> String? = { null },
    claudeApiKeyProvider: () -> String? = { null },
    llamaApiKeyProvider: () -> String? = { null },
    grokApiKeyProvider: () -> String? = { null },
    museApiKeyProvider: () -> String? = { null },
    openJarvisEndpointProvider: () -> String? = { null },
    openJarvisTokenProvider: () -> String? = { null },
    internal val approvalSession: VeerAgentApprovalSession = VeerAgentApprovalSession(),
    internal val taskLifecycle: AgentTaskLifecycle = AgentTaskLifecycle(),
    transport: VeerGeminiAgentTransport = VeerGeminiHttpTransport(),
    openAiTransport: VeerOpenAiAgentTransport = VeerOpenAiHttpTransport(),
    claudeTransport: VeerClaudeAgentTransport = VeerClaudeHttpTransport(),
    llamaTransport: VeerCompatibleChatAgentTransport = VeerCompatibleChatAgentHttpTransport(),
    grokTransport: VeerCompatibleChatAgentTransport = VeerCompatibleChatAgentHttpTransport(),
    museTransport: VeerMuseAgentTransport = VeerMuseHttpTransport(),
    providerOrder: List<AiProvider> = defaultProviderOrder,
    webSearch: (String) -> String = { "VEER Web Search is not configured. Set the VEER Cloud URL and API token in Settings." }
) {
    internal val brain = VeerAgentBrain(
        gateway = VeerMultiProviderModelGateway(
            mapOf(
                AiProvider.GEMINI to VeerGeminiModelGateway(apiKeyProvider, transport),
                AiProvider.OPENAI to VeerOpenAiModelGateway(openAiApiKeyProvider, openAiTransport),
                AiProvider.ANTHROPIC to VeerClaudeModelGateway(claudeApiKeyProvider, claudeTransport),
                AiProvider.LLAMA to VeerCompatibleChatAgent(
                    AiProvider.LLAMA, "https://api.groq.com/openai/v1/chat/completions",
                    "llama-3.3-70b-versatile", llamaApiKeyProvider, llamaTransport
                ),
                AiProvider.MUSE to VeerMuseModelGateway(museApiKeyProvider, museTransport),
                AiProvider.GROK to VeerCompatibleChatAgent(
                    AiProvider.GROK, "https://api.x.ai/v1/chat/completions",
                    "grok-3-mini", grokApiKeyProvider, grokTransport
                ),
                AiProvider.OPENJARVIS to VeerOpenJarvisModelGateway(
                    VeerOpenJarvisClient(openJarvisEndpointProvider, openJarvisTokenProvider)
                )
            )
        ),
        tools = VeerAndroidAppToolExecutor(
            outcomeVerifier = outcomeVerifier,
            webSearch = webSearch,
            dispatchApprovedAction = dispatchApprovedAction
        ),
        approval = approvalSession,
        providerOrder = providerOrder,
        taskLifecycle = taskLifecycle
    )

    fun setProviderOrder(order: List<AiProvider>) = brain.setProviderOrder(order)

    companion object {
        val defaultProviderOrder = listOf(AiProvider.GEMINI, AiProvider.OPENAI, AiProvider.ANTHROPIC, AiProvider.MUSE, AiProvider.LLAMA, AiProvider.GROK, AiProvider.OPENJARVIS)

        fun providerOrderForSelection(selection: String): List<AiProvider> = when (selection) {
            "GEMINI" -> listOf(AiProvider.GEMINI, AiProvider.OPENAI, AiProvider.ANTHROPIC, AiProvider.MUSE, AiProvider.LLAMA, AiProvider.GROK)
            "OPENAI" -> listOf(AiProvider.OPENAI, AiProvider.GEMINI, AiProvider.ANTHROPIC, AiProvider.MUSE, AiProvider.LLAMA, AiProvider.GROK)
            "CLAUDE" -> listOf(AiProvider.ANTHROPIC, AiProvider.OPENAI, AiProvider.GEMINI, AiProvider.MUSE, AiProvider.LLAMA, AiProvider.GROK)
            "MUSE" -> listOf(AiProvider.MUSE, AiProvider.GEMINI, AiProvider.OPENAI, AiProvider.ANTHROPIC, AiProvider.LLAMA, AiProvider.GROK)
            "LLAMA" -> listOf(AiProvider.LLAMA, AiProvider.GROK, AiProvider.MUSE, AiProvider.GEMINI, AiProvider.OPENAI, AiProvider.ANTHROPIC)
            "GROK" -> listOf(AiProvider.GROK, AiProvider.LLAMA, AiProvider.MUSE, AiProvider.GEMINI, AiProvider.OPENAI, AiProvider.ANTHROPIC, AiProvider.OPENJARVIS)
            "OPENJARVIS" -> listOf(AiProvider.OPENJARVIS, AiProvider.GEMINI, AiProvider.OPENAI, AiProvider.ANTHROPIC, AiProvider.MUSE, AiProvider.LLAMA, AiProvider.GROK)
            else -> defaultProviderOrder
        }
    }
}
