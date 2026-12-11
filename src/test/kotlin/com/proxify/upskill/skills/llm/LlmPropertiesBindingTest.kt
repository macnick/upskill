package com.proxify.upskill.skills.llm

import com.proxify.upskill.skills.config.LlmConfig
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer
import org.springframework.boot.test.context.runner.ApplicationContextRunner
import java.time.Duration

/**
 * Binds [LlmProperties] through the same machinery the application uses, so a key in
 * `application.yml` that does not match a field cannot slip through, and so the placeholders that
 * read `LLM_*` are exercised.
 */
class LlmPropertiesBindingTest {
    private val runner =
        ApplicationContextRunner()
            .withInitializer(ConfigDataApplicationContextInitializer())
            .withUserConfiguration(LlmConfig::class.java)

    @Test
    fun `the shipped configuration supplies a usable model and timeouts`() {
        runner.run { context ->
            assertThat(context).hasNotFailed()

            val properties = context.getBean(LlmProperties::class.java)
            assertThat(properties.baseUrl).isNotBlank()
            assertThat(properties.model).isNotBlank()
            assertThat(properties.connectTimeout).isEqualTo(Duration.ofSeconds(5))
            assertThat(properties.readTimeout).isEqualTo(Duration.ofMinutes(1))
            // Zero in the shipped config: the path planner owns the two-request budget.
            assertThat(properties.maxRetries).isZero()
        }
    }

    @Test
    fun `explicit property sources override the defaults`() {
        runner
            .withPropertyValues(
                "upskill.llm.base-url=https://example.test/v9",
                "upskill.llm.api-key=sk-from-test",
                "upskill.llm.model=model/from-test",
                "upskill.llm.connect-timeout=PT7S",
                "upskill.llm.read-timeout=PT90S",
                "upskill.llm.max-retries=3",
            ).run { context ->
                val properties = context.getBean(LlmProperties::class.java)

                assertThat(properties.baseUrl).isEqualTo("https://example.test/v9")
                assertThat(properties.apiKey).isEqualTo("sk-from-test")
                assertThat(properties.model).isEqualTo("model/from-test")
                assertThat(properties.connectTimeout).isEqualTo(Duration.ofSeconds(7))
                assertThat(properties.readTimeout).isEqualTo(Duration.ofSeconds(90))
                assertThat(properties.configured).isTrue()
            }
    }

    @Test
    fun `an out-of-range retry count prevents the context from starting`() {
        runner
            .withPropertyValues("upskill.llm.max-retries=99")
            .run { context ->
                assertThat(context).hasFailed()
                // The bean wrapper hides the invariant message, so assert on the root cause.
                assertThat(context.startupFailure).rootCause().hasMessageContaining("max-retries")
            }
    }
}
