package com.veer.assistant

/**
 * Decides what the app may do with a task snapshot found after process restart.
 *
 * A lifecycle snapshot intentionally contains no request or tool payload, so it
 * can never be sufficient authority to replay an action. In particular, an
 * approval recorded before process death is not reusable: the user must approve
 * the exact action again after the app reconstructs and displays it.
 */
enum class AgentTaskRecoveryAction {
    IGNORE_TERMINAL,
    SHOW_FAILURE,
    ASK_USER_TO_RECONFIRM_RESUME,
    REQUIRE_FRESH_APPROVAL
}

object AgentTaskRecoveryPolicy {
    fun decide(snapshot: AgentTaskSnapshot): AgentTaskRecoveryAction =
        when (snapshot.status) {
            AgentTaskStatus.COMPLETED,
            AgentTaskStatus.CANCELLED -> AgentTaskRecoveryAction.IGNORE_TERMINAL

            AgentTaskStatus.FAILED -> AgentTaskRecoveryAction.SHOW_FAILURE

            AgentTaskStatus.QUEUED,
            AgentTaskStatus.RUNNING -> AgentTaskRecoveryAction.ASK_USER_TO_RECONFIRM_RESUME

            AgentTaskStatus.WAITING_APPROVAL -> AgentTaskRecoveryAction.REQUIRE_FRESH_APPROVAL
        }
}
