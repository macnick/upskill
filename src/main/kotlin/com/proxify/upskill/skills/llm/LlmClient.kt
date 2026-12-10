package com.proxify.upskill.skills.llm

/**
 * The single door through which this service talks to a language model.
 *
 * Everything else in the codebase depends on this interface, which keeps the provider swappable
 * and lets tests replace the model with a stub. Implementations must not throw: a provider that
 * is down is an ordinary Tuesday, and callers should not need try/catch to deal with it.
 */
interface LlmClient {
    /**
     * Asks the model to answer [user] under the instructions in [system].
     *
     * @return [LlmResult.Success] with the model's text, or [LlmResult.Failure] describing why
     *   there is no text to use.
     */
    fun complete(
        system: String,
        user: String,
    ): LlmResult
}
