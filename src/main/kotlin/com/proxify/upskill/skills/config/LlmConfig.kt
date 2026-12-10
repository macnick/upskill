package com.proxify.upskill.skills.config

import com.proxify.upskill.skills.llm.LlmProperties
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.http.client.ClientHttpRequestFactory
import org.springframework.http.client.SimpleClientHttpRequestFactory
import org.springframework.web.client.RestClient

/**
 * Wires the [RestClient.Builder] that `HttpLlmClient` builds its client from.
 *
 * Timeouts are set on the request factory itself: this Spring Boot version does not ship the
 * `ClientHttpRequestFactorySettings` builder the Boot 3 recipe relies on, so configuring
 * [SimpleClientHttpRequestFactory] directly is the smallest thing that works. The factory is
 * installed here rather than inside the client so the client stays a pure transport policy and
 * tests can bind a mock server to the very same builder.
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(LlmProperties::class)
class LlmConfig {
    @Bean
    fun llmRestClientBuilder(properties: LlmProperties): RestClient.Builder =
        RestClient
            .builder()
            .requestFactory(requestFactory(properties))

    private fun requestFactory(properties: LlmProperties): ClientHttpRequestFactory =
        SimpleClientHttpRequestFactory().apply {
            setConnectTimeout(properties.connectTimeout)
            setReadTimeout(properties.readTimeout)
        }
}
