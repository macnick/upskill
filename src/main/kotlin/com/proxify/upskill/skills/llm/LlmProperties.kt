package com.proxify.upskill.skills.llm

import org.springframework.boot.context.properties.ConfigurationProperties
import java.time.Duration

/**
 * Everything needed to reach a language model, bound from the `upskill.llm.*` keys in
 * `application.yml`, which in turn read the `LLM_*` environment variables.
 *
 * [apiKey] is a secret: it is never logged and never leaves this process except in the
 * `Authorization` header of a request to [baseUrl].
 */
@ConfigurationProperties(prefix = "upskill.llm")
data class LlmProperties(
    /** Root of an OpenAI-compatible API, for example `https://openrouter.ai/api/v1`. */
    val baseUrl: String = DEFAULT_BASE_URL,
    /** Bearer token for [baseUrl]. Blank means "not configured", which is not fatal. */
    val apiKey: String = "",
    /** Model identifier passed through to the provider. */
    val model: String = DEFAULT_MODEL,
    /** How long a connection attempt may take. */
    val connectTimeout: Duration = DEFAULT_CONNECT_TIMEOUT,
    /** How long the provider may take to send a response body. */
    val readTimeout: Duration = DEFAULT_READ_TIMEOUT,
    /**
     * How often a failed call is retried. One retry by default: a single extra attempt covers a
     * transient blip without turning an outage into a multi-minute stall.
     */
    val maxRetries: Int = DEFAULT_MAX_RETRIES,
) {
    init {
        require(baseUrl.isNotBlank()) { "upskill.llm.base-url must not be blank" }
        require(model.isNotBlank()) { "upskill.llm.model must not be blank" }
        require(!connectTimeout.isNegative && !connectTimeout.isZero) {
            "upskill.llm.connect-timeout must be positive"
        }
        require(!readTimeout.isNegative && !readTimeout.isZero) {
            "upskill.llm.read-timeout must be positive"
        }
        require(maxRetries in 0..MAX_RETRIES_LIMIT) {
            "upskill.llm.max-retries must be between 0 and $MAX_RETRIES_LIMIT"
        }
    }

    /** True when a token is present, so callers can skip a call that would only fail. */
    val configured: Boolean
        get() = apiKey.isNotBlank()

    companion object {
        const val DEFAULT_BASE_URL = "https://openrouter.ai/api/v1"
        const val DEFAULT_MODEL = "nvidia/nemotron-3.5-lightning:free"
        val DEFAULT_CONNECT_TIMEOUT: Duration = Duration.ofSeconds(5)
        val DEFAULT_READ_TIMEOUT: Duration = Duration.ofMinutes(1)
        const val DEFAULT_MAX_RETRIES = 1

        /** Upper bound so a typo cannot make one request hammer the provider. */
        const val MAX_RETRIES_LIMIT = 3
    }
}
