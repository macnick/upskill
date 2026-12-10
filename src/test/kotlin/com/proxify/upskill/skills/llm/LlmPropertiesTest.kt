package com.proxify.upskill.skills.llm

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatIllegalArgumentException
import org.junit.jupiter.api.Test
import java.time.Duration

/**
 * Invariants of [LlmProperties]. Binding from `application.yml` is covered by
 * [LlmPropertiesBindingTest]; this test pins the guard rails that protect against a typo in the
 * environment.
 */
class LlmPropertiesTest {
    @Test
    fun `defaults point at a reachable OpenAI-compatible endpoint`() {
        val properties = LlmProperties()

        assertThat(properties.baseUrl).isEqualTo(LlmProperties.DEFAULT_BASE_URL)
        assertThat(properties.model).isEqualTo(LlmProperties.DEFAULT_MODEL)
        assertThat(properties.connectTimeout).isEqualTo(Duration.ofSeconds(5))
        assertThat(properties.readTimeout).isEqualTo(Duration.ofSeconds(60))
        assertThat(properties.maxRetries).isEqualTo(1)
    }

    @Test
    fun `a blank api key means the client is not configured`() {
        assertThat(LlmProperties(apiKey = "").configured).isFalse()
        assertThat(LlmProperties(apiKey = "   ").configured).isFalse()
        assertThat(LlmProperties(apiKey = "sk-secret").configured).isTrue()
    }

    @Test
    fun `a blank base url is rejected`() {
        assertThatIllegalArgumentException()
            .isThrownBy { LlmProperties(baseUrl = " ") }
            .withMessageContaining("base-url")
    }

    @Test
    fun `a blank model is rejected`() {
        assertThatIllegalArgumentException().isThrownBy { LlmProperties(model = "") }.withMessageContaining("model")
    }

    @Test
    fun `non-positive timeouts are rejected`() {
        assertThatIllegalArgumentException()
            .isThrownBy { LlmProperties(connectTimeout = Duration.ZERO) }
            .withMessageContaining("connect-timeout")
        assertThatIllegalArgumentException()
            .isThrownBy { LlmProperties(readTimeout = Duration.ofSeconds(-1)) }
            .withMessageContaining("read-timeout")
    }

    @Test
    fun `retries outside the allowed range are rejected`() {
        assertThatIllegalArgumentException()
            .isThrownBy { LlmProperties(maxRetries = -1) }
            .withMessageContaining("max-retries")
        assertThatIllegalArgumentException()
            .isThrownBy { LlmProperties(maxRetries = LlmProperties.MAX_RETRIES_LIMIT + 1) }
            .withMessageContaining("max-retries")
    }
}
