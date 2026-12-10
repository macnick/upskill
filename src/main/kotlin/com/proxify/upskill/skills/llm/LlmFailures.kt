package com.proxify.upskill.skills.llm

import org.springframework.web.client.ResourceAccessException
import org.springframework.web.client.RestClientResponseException
import java.net.SocketTimeoutException

// Translations from "something went wrong on the wire" into the failure vocabulary of LlmResult.
// Kept outside HttpLlmClient so the client itself stays about the call flow.

/** A provider that answers with a status we did not ask for. The body is deliberately ignored. */
internal fun RestClientResponseException.toLlmFailure(): LlmResult =
    LlmResult.Failure(
        reason = "The provider answered HTTP ${statusCode.value()}.",
        kind = LlmFailureKind.HTTP_ERROR,
    )

/** A socket that never produced a response, split into "too slow" and "never got there". */
internal fun ResourceAccessException.toLlmFailure(): LlmResult =
    if (hasTimeoutCause()) {
        LlmResult.Failure(reason = "The provider did not respond in time.", kind = LlmFailureKind.TIMEOUT)
    } else {
        LlmResult.Failure(
            reason = "The provider could not be reached: ${message ?: javaClass.simpleName}",
            kind = LlmFailureKind.UNREACHABLE,
        )
    }

/** Whether a second attempt is worth making; only transient faults qualify. */
internal fun LlmFailureKind.isRetryable(): Boolean =
    when (this) {
        LlmFailureKind.TIMEOUT, LlmFailureKind.UNREACHABLE -> true
        LlmFailureKind.HTTP_ERROR, LlmFailureKind.EMPTY -> false
    }

/**
 * [ResourceAccessException] wraps the original [java.io.IOException] without exposing its type,
 * so a read timeout is only recognisable by walking the cause chain.
 */
private fun ResourceAccessException.hasTimeoutCause(): Boolean {
    var cause: Throwable? = this
    while (cause != null) {
        if (cause is SocketTimeoutException) {
            return true
        }
        cause = cause.cause
    }
    return false
}
