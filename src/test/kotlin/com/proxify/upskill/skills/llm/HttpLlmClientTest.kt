package com.proxify.upskill.skills.llm

import ch.qos.logback.classic.Level
import com.proxify.upskill.skills.support.LogCapture
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.http.HttpMethod
import org.springframework.http.MediaType
import org.springframework.test.web.client.MockRestServiceServer
import org.springframework.test.web.client.match.MockRestRequestMatchers.header
import org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath
import org.springframework.test.web.client.match.MockRestRequestMatchers.method
import org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo
import org.springframework.test.web.client.response.MockRestResponseCreators.withException
import org.springframework.test.web.client.response.MockRestResponseCreators.withServerError
import org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess
import org.springframework.web.client.RestClient
import tools.jackson.databind.json.JsonMapper
import java.net.SocketTimeoutException
import java.net.UnknownHostException

/**
 * [HttpLlmClient] against a mocked HTTP layer.
 *
 * Every case asserts the [LlmResult] the caller sees, which is the whole point of the abstraction:
 * the caller must be able to branch without catching anything.
 */
class HttpLlmClientTest {
    private lateinit var server: MockRestServiceServer

    @BeforeEach
    fun bindServer() {
        // Binding replaces the request factory on this builder, so it has to happen before the
        // client builds its own client from the very same builder.
        val builder = RestClient.builder()
        server = MockRestServiceServer.bindTo(builder).build()
        client = HttpLlmClient(properties = PROPERTIES, restClientBuilder = builder, mapper = MAPPER)
    }

    private lateinit var client: HttpLlmClient

    @Test
    fun `a successful completion returns the message content`() {
        server
            .expect(requestTo(BASE + "/chat/completions"))
            .andExpect(method(HttpMethod.POST))
            .andExpect(header("Authorization", "Bearer $API_KEY"))
            .andExpect(jsonPath("\$.model").value(PROPERTIES.model))
            .andExpect(jsonPath("\$.temperature").value(0.2))
            .andExpect(jsonPath("\$.response_format.type").value("json_object"))
            .andExpect(jsonPath("\$.messages[0].role").value("system"))
            .andExpect(jsonPath("\$.messages[0].content").value("Be terse."))
            .andExpect(jsonPath("\$.messages[1].role").value("user"))
            .andExpect(jsonPath("\$.messages[1].content").value("Say hi."))
            .andRespond(withSuccess(COMPLETION_BODY, MediaType.APPLICATION_JSON))

        val result = client.complete(system = "Be terse.", user = "Say hi.")

        assertThat(result).isEqualTo(LlmResult.Success("hi there"))
        server.verify()
    }

    @Test
    fun `a server error is reported as HTTP_ERROR and is not retried`() {
        server
            .expect(requestTo(BASE + "/chat/completions"))
            .andRespond(withServerError().body("upstream exploded"))

        val result = client.complete(system = "s", user = "u")

        assertThat(result).isInstanceOf(LlmResult.Failure::class.java)
        val failure = result as LlmResult.Failure
        assertThat(failure.kind).isEqualTo(LlmFailureKind.HTTP_ERROR)
        assertThat(failure.reason).contains("500").doesNotContain("upstream exploded")
        server.verify()
    }

    @Test
    fun `a read timeout is reported as TIMEOUT after the retries are used up`() {
        // maxRetries = 1, so a timeout is attempted twice before being reported.
        server
            .expect(requestTo(BASE + "/chat/completions"))
            .andRespond(withException(SocketTimeoutException("Read timed out")))
        server
            .expect(requestTo(BASE + "/chat/completions"))
            .andRespond(withException(SocketTimeoutException("Read timed out")))

        val result = client.complete(system = "s", user = "u")

        assertThat((result as LlmResult.Failure).kind).isEqualTo(LlmFailureKind.TIMEOUT)
        assertThat(result.reason).contains("in time")
        server.verify()
    }

    @Test
    fun `an unreachable host is reported as UNREACHABLE`() {
        server
            .expect(requestTo(BASE + "/chat/completions"))
            .andRespond(withException(UnknownHostException("no such host")))
        server
            .expect(requestTo(BASE + "/chat/completions"))
            .andRespond(withException(UnknownHostException("no such host")))

        val result = client.complete(system = "s", user = "u")

        assertThat((result as LlmResult.Failure).kind).isEqualTo(LlmFailureKind.UNREACHABLE)
        server.verify()
    }

    @Test
    fun `an empty body is reported as EMPTY`() {
        server
            .expect(requestTo(BASE + "/chat/completions"))
            .andRespond(withSuccess("", MediaType.APPLICATION_JSON))

        val result = client.complete(system = "s", user = "u")

        assertThat((result as LlmResult.Failure).kind).isEqualTo(LlmFailureKind.EMPTY)
        server.verify()
    }

    @Test
    fun `a completion with blank content is reported as EMPTY`() {
        server
            .expect(requestTo(BASE + "/chat/completions"))
            .andRespond(withSuccess(BLANK_CONTENT_BODY, MediaType.APPLICATION_JSON))

        val result = client.complete(system = "s", user = "u")

        assertThat((result as LlmResult.Failure).kind).isEqualTo(LlmFailureKind.EMPTY)
        server.verify()
    }

    @Test
    fun `a body that is not JSON is reported as EMPTY, not thrown`() {
        server
            .expect(requestTo(BASE + "/chat/completions"))
            .andRespond(withSuccess("<html>gateway</html>", MediaType.TEXT_HTML))

        val result = client.complete(system = "s", user = "u")

        assertThat((result as LlmResult.Failure).kind).isEqualTo(LlmFailureKind.EMPTY)
        assertThat(result.reason).contains("not JSON")
        server.verify()
    }

    @Test
    fun `a well-formed envelope without choices is reported as EMPTY`() {
        server
            .expect(requestTo(BASE + "/chat/completions"))
            .andRespond(withSuccess("""{"id":"gen-1","model":"some-model"}""", MediaType.APPLICATION_JSON))

        val result = client.complete(system = "s", user = "u")

        assertThat((result as LlmResult.Failure).kind).isEqualTo(LlmFailureKind.EMPTY)
        server.verify()
    }

    @Test
    fun `a missing api key short-circuits before any HTTP call`() {
        val unconfigured =
            HttpLlmClient(
                properties = PROPERTIES.copy(apiKey = ""),
                restClientBuilder = RestClient.builder(),
                mapper = MAPPER,
            )

        val result = unconfigured.complete(system = "s", user = "u")

        assertThat((result as LlmResult.Failure).kind).isEqualTo(LlmFailureKind.UNREACHABLE)
        assertThat(result.reason).contains("No API key configured").contains("LLM_API_KEY")
        // The server never received anything: the client's own guard fired first.
        server.verify()
    }

    @Test
    fun `a missing api key announces fallback-only mode once, at construction`() {
        // The bean is built once when the application starts, so "at construction" and "at startup"
        // are the same moment; capture starts first so the line cannot be missed.
        LogCapture(HttpLlmClient::class.java).use { logs ->
            val unconfigured =
                HttpLlmClient(
                    properties = PROPERTIES.copy(apiKey = ""),
                    restClientBuilder = RestClient.builder(),
                    mapper = MAPPER,
                )
            unconfigured.complete(system = "s", user = "u")
            unconfigured.complete(system = "s", user = "u")

            val startup = logs.messagesContaining(Level.WARN, "fallback-only mode")
            assertThat(startup).hasSize(1)
            assertThat(startup.single()).contains("No LLM API key configured").contains("LLM_API_KEY")
        }
    }

    @Test
    fun `a configured key stays quiet about fallback-only mode at startup`() {
        LogCapture(HttpLlmClient::class.java).use { logs ->
            HttpLlmClient(properties = PROPERTIES, restClientBuilder = RestClient.builder(), mapper = MAPPER)

            assertThat(logs.messagesContaining(Level.WARN, "fallback-only mode")).isEmpty()
        }
    }

    @Test
    fun `a retry succeeds when the first attempt fails transiently`() {
        val builder = RestClient.builder()
        val retryServer = MockRestServiceServer.bindTo(builder).ignoreExpectOrder(false).build()
        retryServer
            .expect(requestTo(BASE + "/chat/completions"))
            .andRespond(withException(SocketTimeoutException("Read timed out")))
        retryServer
            .expect(requestTo(BASE + "/chat/completions"))
            .andRespond(withSuccess(COMPLETION_BODY, MediaType.APPLICATION_JSON))
        val retryingClient = HttpLlmClient(PROPERTIES, builder, JsonMapper.builder().build())

        val result = retryingClient.complete(system = "s", user = "u")

        assertThat(result).isEqualTo(LlmResult.Success("hi there"))
        retryServer.verify()
    }

    @Test
    fun `maxRetries zero means a single attempt`() {
        val builder = RestClient.builder()
        val singleServer = MockRestServiceServer.bindTo(builder).build()
        singleServer
            .expect(requestTo(BASE + "/chat/completions"))
            .andRespond(withException(SocketTimeoutException("Read timed out")))
        val noRetryClient = HttpLlmClient(PROPERTIES.copy(maxRetries = 0), builder, JsonMapper.builder().build())

        val result = noRetryClient.complete(system = "s", user = "u")

        assertThat((result as LlmResult.Failure).kind).isEqualTo(LlmFailureKind.TIMEOUT)
        singleServer.verify()
    }

    private companion object {
        const val BASE = "https://llm.test/api/v1"
        const val API_KEY = "sk-test-key"
        val MAPPER = JsonMapper.builder().build()
        const val COMPLETION_BODY = """{"choices":[{"index":0,"message":{"role":"assistant","content":"hi there"}}]}"""
        const val BLANK_CONTENT_BODY = """{"choices":[{"message":{"content":"   "}}]}"""
        val PROPERTIES = LlmProperties(baseUrl = BASE, apiKey = API_KEY, model = "test-model", maxRetries = 1)
    }
}
