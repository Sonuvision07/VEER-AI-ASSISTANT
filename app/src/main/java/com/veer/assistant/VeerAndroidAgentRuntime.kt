package com.veer.assistant

/**
 * Composition root for VEER's Android agent runtime.
 * Free mode uses Gemini, Groq-hosted open models, then OpenRouter free routing.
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
    openRouterApiKeyProvider: () -> String? = { null },
    internal val approvalSession: VeerAgentApprovalSession = VeerAgentApprovalSession(),
    internal val taskLifecycle: AgentTaskLifecycle = AgentTaskLifecycle(),
    transport: VeerGeminiAgentTransport = VeerGeminiHttpTransport(),
    openAiTransport: VeerOpenAiAgentTransport = VeerOpenAiHttpTransport(),
    claudeTransport: VeerClaudeAgentTransport = VeerClaudeHttpTransport(),
    llamaTransport: VeerCompatibleChatAgentTransport = VeerCompatibleChatAgentHttpTransport(),
    grokTransport: VeerCompatibleChatAgentTransport = VeerCompatibleChatAgentHttpTransport(),
    museTransport: VeerMuseAgentTransport = VeerMuseHttpTransport(),
    openRouterTransport: VeerCompatibleChatAgentTransport = VeerCompatibleChatAgentHttpTransport(),
    quota: VeerFreeProviderQuota = VeerFreeProviderQuota(),
    providerOrder: List<AiProvider> = defaultProviderOrder
) {
    internal val brain = VeerAgentBrain(
        gateway = VeerQuotaLimitedGateway(
            VeerMultiProviderModelGateway(
                mapOf(
                    AiProvider.GEMINI to VeerGeminiModelGateway(apiKeyProvider, transport),
                    AiProvider.OPENAI to VeerOpenAiModelGateway(openAiApiKeyProvider, openAiTransport),
                    AiProvider.ANTHROPIC to VeerClaudeModelGateway(claudeApiKeyProvider, claudeTransport),
                    AiProvider.LLAMA to VeerCompatibleChatAgent(
                        AiProvider.LLAMA, "https://api.groq.com/openai/v1/chat/completions",
                        "openai/gpt-oss-120b", llamaApiKeyProvider, llamaTransport
                    ),
                    AiProvider.MUSE to VeerMuseModelGateway(museApiKeyProvider, museTransport),
                    AiProvider.GROK to VeerCompatibleChatAgent(
                        AiProvider.GROK, "https://api.x.ai/v1/chat/completions",
                        "grok-3-mini", grokApiKeyProvider, grokTransport
                    ),
                    AiProvider.OPENROUTER to VeerCompatibleChatAgent(
                        AiProvider.OPENROUTER, "https://openrouter.ai/api/v1/chat/completions",
                        "openrouter/free", openRouterApiKeyProvider, openRouterTransport
                    )
                )
            ),
            quota
        ),
        tools = VeerAndroidAppToolExecutor(outcomeVerifier, dispatchApprovedAction),
        approval = approvalSession,
        providerOrder = providerOrder,
        taskLifecycle = taskLifecycle
    )

    fun setProviderOrder(order: List<AiProvider>) = brain.setProviderOrder(order)

    companion object {
        val defaultProviderOrder = listOf(AiProvider.GEMINI, AiProvider.OPENAI, AiProvider.ANTHROPIC, AiProvider.MUSE, AiProvider.LLAMA, AiProvider.GROK)
        fun providerOrderForSelection(selection: String): List<AiProvider> =
            VeerFreeProviderPolicy.orderForSelection(selection)
    }
}
