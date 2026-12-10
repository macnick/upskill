package com.proxify.upskill.skills.llm

/**
 * Why a call to the language model did not produce usable text.
 *
 * The kinds are deliberately coarse: callers react to them ("fall back", "tell the user the
 * provider is down") and never to a transport exception class.
 */
enum class LlmFailureKind {
    /** The provider was contacted but did not answer within the configured timeouts. */
    TIMEOUT,

    /** The provider answered with a non-2xx status. */
    HTTP_ERROR,

    /** The provider answered successfully but the payload carried no text we could use. */
    EMPTY,

    /** The provider could not be reached, or the client is not configured. */
    UNREACHABLE,
}
