package com.proxify.upskill.skills.llm

import org.slf4j.LoggerFactory
import org.springframework.http.HttpHeaders
import org.springframework.http.MediaType
import org.springframework.stereotype.Component
import org.springframework.web.client.ResourceAccessException
import org.springframework.web.client.RestClient
import org.springframework.web.client.RestClientResponseException
import tools.jackson.databind.json.JsonMapper

/**
 * Calls an OpenAI-compatible `POST /chat/completions` endpoint over HTTP.
 *
 * [complete] never throws: transport failures, non-2xx statuses and unparsable bodies all come
 * back as [LlmResult.Failure]. Transient failures are retried up to `upskill.llm.max-retries`
 * times before being reported.
 *
 * Logs name the model, the status and the failure kind. They never contain the API key, the
 * prompts or a raw provider body, because those carry credentials and user content.
 */
@Component
class HttpLlmClient(
    private val properties: LlmProperties,
    restClientBuilder: RestClient.Builder,
    private val mapper: JsonMapper,
) : LlmClient {
    private val log = LoggerFactory.getLogger(HttpLlmClient::class.java)

    init {
        // Once, at startup, rather than once per call: a missing key is not a malfunction and the
        // application is meant to run this way, but it should not be silent either - every path then
        // carries a notice, and this line is what tells a reader where that came from.
        if (!properties.configured) {
            log.warn(
                "No LLM API key configured: starting in fallback-only mode. Plans will be rule-based " +
                    "and say so. Set LLM_API_KEY (or OPENROUTER_API_KEY) to enable the AI planner.",
            )
        }
    }

    private val restClient: RestClient =
        restClientBuilder
            .baseUrl(properties.baseUrl)
            .defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer ${properties.apiKey}")
            .build()

    override fun complete(
        system: String,
        user: String,
    ): LlmResult {
        if (!properties.configured) {
            return notConfigured()
        }
        val maxAttempts = properties.maxRetries + 1
        var attemptsMade = 0
        while (true) {
            attemptsMade++
            val result = attemptCompletion(system, user, attemptsMade, maxAttempts)
            if (result.isFinal(attemptsMade, maxAttempts)) {
                return result
            }
        }
    }

    private fun attemptCompletion(
        system: String,
        user: String,
        attempt: Int,
        maxAttempts: Int,
    ): LlmResult = callProvider(system, user).also { logFailure(it, attempt, maxAttempts) }

    /**
     * LlmClient's contract is that a broken provider is a value, never an exception, so the last
     * catch below has to be broad. The kind it reports is UNREACHABLE, which is the only honest
     * reading of "something we did not predict".
     */
    @Suppress("TooGenericExceptionCaught")
    private fun callProvider(
        system: String,
        user: String,
    ): LlmResult =
        try {
            requestCompletion(system, user)
        } catch (transportFailure: ResourceAccessException) {
            transportFailure.toLlmFailure()
        } catch (statusFailure: RestClientResponseException) {
            statusFailure.toLlmFailure()
        } catch (unexpectedFailure: Exception) {
            LlmResult.Failure(
                reason = "Unexpected LLM client error: ${unexpectedFailure.javaClass.simpleName}",
                kind = LlmFailureKind.UNREACHABLE,
            )
        }

    private fun requestCompletion(
        system: String,
        user: String,
    ): LlmResult {
        val request =
            ChatCompletionRequest(
                model = properties.model,
                temperature = TEMPERATURE,
                responseFormat = ResponseFormat(type = JSON_OBJECT),
                messages =
                    listOf(
                        ChatMessage(role = "system", content = system),
                        ChatMessage(role = "user", content = user),
                    ),
            )
        val response =
            restClient
                .post()
                .uri(COMPLETIONS_PATH)
                .contentType(MediaType.APPLICATION_JSON)
                .accept(MediaType.APPLICATION_JSON)
                .body(request)
                .retrieve()
                .body(String::class.java)
                ?: ""

        return if (response.isBlank()) {
            LlmResult.Failure(reason = "The provider answered with an empty body.", kind = LlmFailureKind.EMPTY)
        } else {
            parseCompletion(mapper, response)
        }
    }

    private fun LlmResult.isFinal(
        attempt: Int,
        maxAttempts: Int,
    ): Boolean = this !is LlmResult.Failure || !kind.isRetryable() || attempt >= maxAttempts

    private fun logFailure(
        result: LlmResult,
        attempt: Int,
        maxAttempts: Int,
    ) {
        if (result is LlmResult.Failure) {
            log.warn(
                "LLM call failed (kind={}, attempt={}/{}, model={}): {}",
                result.kind,
                attempt,
                maxAttempts,
                properties.model,
                result.reason,
            )
        }
    }

    /**
     * The refusal itself, said without the noise: startup already WARNed that there is no key, so a
     * line per call would repeat a fact the operator cannot change without restarting. Debug level,
     * because the caller surfaces the same reason to the learner in the path's notice.
     */
    private fun notConfigured(): LlmResult =
        LlmResult
            .Failure(
                reason = "No API key configured; set LLM_API_KEY (or OPENROUTER_API_KEY).",
                kind = LlmFailureKind.UNREACHABLE,
            ).also { log.debug("LLM call skipped: {}", it.reason) }

    private companion object {
        const val COMPLETIONS_PATH = "/chat/completions"
        const val TEMPERATURE = 0.2
        const val JSON_OBJECT = "json_object"
    }
}
