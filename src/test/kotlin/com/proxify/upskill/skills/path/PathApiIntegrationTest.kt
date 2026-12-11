package com.proxify.upskill.skills.path

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.core.ParameterizedTypeReference
import org.springframework.http.HttpStatusCode
import org.springframework.http.MediaType
import org.springframework.web.client.RestClient
import java.util.UUID

private typealias JsonObject = Map<String, Any?>

private typealias JsonList = List<JsonObject>

/**
 * Path generation and retrieval over HTTP against the real context, catalogs and H2 database.
 *
 * Uses [RestClient] and JSON-tree assertions for the reasons recorded in Decision D8.
 *
 * `upskill.llm.api-key=` pins the model off rather than leaving it to the environment. An exported
 * `OPENROUTER_API_KEY` in a developer's shell would otherwise make these tests call the real
 * provider - slow, billed, and capable of turning a green suite red with a good mood.
 */
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = ["upskill.llm.api-key="],
)
class PathApiIntegrationTest {
    @LocalServerPort
    private var port: Int = 0

    private lateinit var client: RestClient

    @BeforeEach
    fun connect() {
        client = RestClient.builder().baseUrl("http://localhost:$port").build()
    }

    @Test
    fun `generating then fetching returns the same steps`() {
        val profileId = createProfile(PYTHON_DEV_BODY)

        val generated = post(pathUrl(profileId))
        assertThat(generated.statusCode.value()).isEqualTo(200)

        val body = requireNotNull(generated.body)
        assertThat(body["source"]).isEqualTo("FALLBACK")
        // No key is configured in tests, so the planner asked, was told "no key", and says so rather
        // than quietly passing off a rule-based plan as an AI one.
        assertThat(body["notice"].toString()).startsWith("AI planner unavailable, used rule-based plan: ")
        assertThat(stepsOf(body).map { it.string("origin") }).allMatch { it == StepOrigin.RULES.name }
        assertThat(stepIdsOf(body["steps"])).isNotEmpty
        assertThat(body["totalMinutes"] as Int).isPositive()
        assertThat(body["estimatedDays"] as Int).isPositive()
        assertThat(statuses(body)).allMatch { it == StepStatus.TODO.name }

        val fetched = get(pathUrl(profileId))
        assertThat(fetched.statusCode.value()).isEqualTo(200)
        assertThat(fetched.body).isEqualTo(body)
    }

    @Test
    fun `every scheduled step carries a title, a reason and catalog links`() {
        val profileId = createProfile(PYTHON_DEV_BODY)

        val steps = entriesOf(requireNotNull(post(pathUrl(profileId)).body)["steps"])

        assertThat(steps).isNotEmpty
        steps.forEach { step ->
            assertThat(step["title"].toString()).isNotBlank()
            assertThat(step["why"].toString()).isNotBlank()
            assertThat(step["estMinutes"] as Int).isPositive()
            assertThat(step["status"]).isEqualTo(StepStatus.TODO.name)
            assertThat(entriesOf(step["resources"])).isNotEmpty()
        }
    }

    @Test
    fun `a python developer skips collection steps instead of being scheduled for them`() {
        val profileId = createProfile(PYTHON_DEV_BODY)

        val body = requireNotNull(post(pathUrl(profileId)).body)
        val scheduled = stepIdsOf(body["steps"])
        val skipped = stepIdsOf(body["skipped"])

        assertThat(scheduled).doesNotContain(COLLECTIONS_BASICS)
        assertThat(skipped).contains(COLLECTIONS_BASICS)
        assertThat(body["skipped"]).isInstanceOf(List::class.java)
    }

    @Test
    fun `generating again replaces the stored path and starts statuses over`() {
        val profileId = createProfile(PYTHON_DEV_BODY)
        val first = requireNotNull(post(pathUrl(profileId)).body)

        val second = requireNotNull(post(pathUrl(profileId)).body)

        assertThat(stepIdsOf(second["steps"])).isEqualTo(stepIdsOf(first["steps"]))
        assertThat(second["estimatedDays"]).isEqualTo(first["estimatedDays"])
        assertThat(statuses(second)).allMatch { it == StepStatus.TODO.name }
        assertThat(get(pathUrl(profileId)).body).isEqualTo(second)
    }

    @Test
    fun `reading a path before one is generated gives a 404 problem`() {
        val profileId = createProfile(PYTHON_DEV_BODY)

        val response = get(pathUrl(profileId))

        assertThat(response.statusCode.value()).isEqualTo(404)
        assertThat(requireNotNull(response.body)["title"]).isEqualTo("Path not found")
        assertThat(requireNotNull(response.body)["profileId"]).isEqualTo(profileId)
    }

    @Test
    fun `an unknown profile id gives the shared profile 404`() {
        val response = post(pathUrl(UUID.randomUUID().toString()))

        assertThat(response.statusCode.value()).isEqualTo(404)
        assertThat(requireNotNull(response.body)["title"]).isEqualTo("Profile not found")
    }

    private fun createProfile(body: String): String {
        val response =
            client
                .post()
                .uri(PROFILES_URL)
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .onStatus(HttpStatusCode::isError, IGNORE_ERRORS)
                .toEntity(MAP_TYPE)

        assertThat(response.statusCode.value()).isEqualTo(201)
        return requireNotNull(response.body)["id"] as String
    }

    private fun post(url: String) =
        client
            .post()
            .uri(url)
            .retrieve()
            .onStatus(HttpStatusCode::isError, IGNORE_ERRORS)
            .toEntity(MAP_TYPE)

    private fun get(url: String) =
        client
            .get()
            .uri(url)
            .retrieve()
            .onStatus(HttpStatusCode::isError, IGNORE_ERRORS)
            .toEntity(MAP_TYPE)

    private fun stepIdsOf(value: Any?): List<String> = entriesOf(value).map { it.string("stepId") }

    private fun statuses(response: JsonObject): List<String> = entriesOf(response["steps"]).map { it.string("status") }

    private fun stepsOf(response: JsonObject): List<Map<*, *>> = entriesOf(response["steps"])

    /**
     * Reads a JSON array of objects. `Map<*, *>` is reifiable, so unlike casting to a concrete
     * `Map<String, Any?>` this keeps the compiler from warning about an unchecked cast.
     */
    private fun entriesOf(value: Any?): List<Map<*, *>> {
        val rows: List<*> = value as? List<*> ?: return emptyList()
        return rows.filterIsInstance<Map<*, *>>()
    }

    private fun Map<*, *>.string(key: String): String = this[key] as String

    private companion object {
        const val PROFILES_URL = "/api/profiles"
        const val COLLECTIONS_BASICS = "kotlin-collections-basics"

        fun pathUrl(profileId: String) = "$PROFILES_URL/$profileId/path"

        /** A confident Python developer: enough coverage to skip some Kotlin steps, not all. */
        const val PYTHON_DEV_BODY =
            """{"goal":{"type":"STACK","label":"Kotlin + Spring Boot backend","targetSkillIds":[124,80],""" +
                """"minutesPerDay":45},"skills":[{"skillId":75,"level":4,"years":5.0}]}"""

        val MAP_TYPE: ParameterizedTypeReference<JsonObject> = object : ParameterizedTypeReference<JsonObject>() {}

        /** Keeps 4xx responses as responses so the tests can assert on them. */
        val IGNORE_ERRORS: RestClient.ResponseSpec.ErrorHandler = RestClient.ResponseSpec.ErrorHandler { _, _ -> }
    }
}
