package com.proxify.upskill.skills.llm

import tools.jackson.core.JacksonException
import tools.jackson.databind.json.JsonMapper

/**
 * Reads the answer out of an OpenAI-compatible completion envelope.
 *
 * A body we cannot understand is reported as [LlmFailureKind.EMPTY] rather than crashing the
 * caller: from the point of view of the features using [LlmClient] "no answer" is the same whether
 * the provider said nothing or said it in a shape we do not know.
 */
internal fun parseCompletion(
    mapper: JsonMapper,
    response: String,
): LlmResult {
    val content =
        try {
            mapper
                .readTree(response)
                .path("choices")
                .path(FIRST_CHOICE)
                .path("message")
                .path("content")
                .asString("")
        } catch (ignored: JacksonException) {
            return LlmResult.Failure(
                reason = "The provider answered with a body that is not JSON.",
                kind = LlmFailureKind.EMPTY,
            )
        }

    return if (content.isNullOrBlank()) {
        LlmResult.Failure(reason = "The response carried no message content.", kind = LlmFailureKind.EMPTY)
    } else {
        LlmResult.Success(content)
    }
}

private const val FIRST_CHOICE = 0
