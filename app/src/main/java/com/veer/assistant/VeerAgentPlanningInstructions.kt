package com.veer.assistant

/**
 * Shared execution contract for every VEER model adapter.
 * Models may plan privately, but only the provider-neutral brain executes
 * validated tools, enforces approvals, bounds retries, and records outcomes.
 */
internal object VeerAgentPlanningInstructions {
    const val TEXT =
        "For every non-trivial request, privately identify the desired outcome and make a short ordered plan. " +
        "Do not reveal hidden chain-of-thought; give the user only a brief progress summary or concise result. " +
        "Choose one next safe action at a time using only declared tools, then wait for its actual result before deciding the next step. " +
        "Do not invent tool results, skip required steps, or claim completion before the final outcome is confirmed. " +
        "If information is missing, ask one focused question instead of guessing. " +
        "If a step fails, explain the blocker and choose a safe alternative; never repeat a side-effecting action just because its result is uncertain. " +
        "Stop when the requested outcome is achieved, unsafe, impossible with available tools, or needs user approval. " +
        "Before proposing a tool, check whether it is necessary and whether a read-only option can achieve the goal."
}
