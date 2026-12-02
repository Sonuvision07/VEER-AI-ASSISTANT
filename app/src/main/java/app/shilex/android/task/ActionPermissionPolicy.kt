package app.shilex.android.task

/**
 * Fail-closed check that every high-impact tool has a real user-consent path.
 *
 * ExternalConfirmation means the tool only prepares an action in another app and the user
 * completes it there. SpokenConfirmation is reserved for tools that independently verify
 * the user's fresh words (for example Replies.send via VoiceConsent).
 */
object ActionPermissionPolicy {
    fun mayRun(capability: Capability): Boolean = when (capability.risk) {
        Risk.Low, Risk.Medium -> true
        Risk.High, Risk.Financial -> when (capability.authorization) {
            AuthorizationMode.Automatic -> false
            AuthorizationMode.ExternalConfirmation -> capability.finish == Finish.User
            AuthorizationMode.SpokenConfirmation -> capability.finish == Finish.Phone
            AuthorizationMode.HybridConfirmation -> true
        }
    }

    fun unprotectedHighImpact(capabilities: Collection<Capability>): List<String> =
        capabilities.filterNot(::mayRun)
            .filter { it.risk >= Risk.High }
            .map { it.tool }
            .sorted()
}
