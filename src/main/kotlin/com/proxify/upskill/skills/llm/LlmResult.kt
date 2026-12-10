package com.proxify.upskill.skills.llm

/**
 * Outcome of one language-model call.
 *
 * [LlmClient.complete] never throws, so every error path has to be representable here; callers
 * `when` over the two cases instead of guarding against exceptions.
 */
sealed interface LlmResult {
    /** The provider answered with text. */
    data class Success(
        val text: String,
    ) : LlmResult

    /** The provider did not answer usefully. [reason] is safe to log and to show to a user. */
    data class Failure(
        val reason: String,
        val kind: LlmFailureKind,
    ) : LlmResult {
        init {
            require(reason.isNotBlank()) { "Failure must carry a reason that explains itself" }
        }
    }
}
