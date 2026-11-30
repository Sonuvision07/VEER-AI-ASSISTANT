package com.veer.assistant

/** Plain-text OpenJarvis provider. It intentionally exposes no tool/function calling. */
internal class VeerOpenJarvisModelGateway(
    private val client: VeerOpenJarvisClient
) : ModelGateway {
    override fun isAvailable(provider: AiProvider): Boolean = provider == AiProvider.OPENJARVIS && client.isConfigured()

    override fun decide(provider: AiProvider, turn: AgentTurn): AgentDecision {
        require(provider == AiProvider.OPENJARVIS) { "OpenJarvis gateway cannot serve another provider." }
        val prompt = buildString {
            append("You are VEER, a helpful personal assistant. Reply naturally in Hindi/Hinglish. ")
            append("Do not claim to perform device actions. Device actions are handled separately by VEER and require approval.\n\n")
            append("User request:\n").append(turn.userRequest.take(3500))
            if (turn.memory.isNotEmpty()) append("\n\nRelevant memory:\n").append(turn.memory.takeLast(6).joinToString("\n").take(1800))
            if (turn.recentConversation.isNotEmpty()) append("\n\nRecent conversation:\n").append(turn.recentConversation.takeLast(6).joinToString("\n").take(1800))
            if (!turn.previousToolResult.isNullOrBlank()) append("\n\nVEER tool result:\n").append(turn.previousToolResult.take(2000))
        }
        return AgentDecision(client.ask(prompt, turn.cancellationToken))
    }
}
