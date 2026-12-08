package com.proxify.upskill.skills.profile

import com.proxify.upskill.skills.catalog.GoalType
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
 * Exercises the HTTP endpoints against the real application context, taxonomy and H2 database.
 *
 * Uses [RestClient] rather than TestRestTemplate: Boot 4 only supplies the latter behind an extra
 * annotation, and RestClient matches the project rule of never using RestTemplate. Responses are
 * read as JSON trees so the assertions do not depend on TestRestTemplate's message converters.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ProfileIntegrationTest {
    @LocalServerPort
    private var port: Int = 0

    private lateinit var client: RestClient

    @BeforeEach
    fun connect() {
        client = RestClient.builder().baseUrl("http://localhost:$port").build()
    }

    @Test
    fun `creates a profile and reads it back with taxonomy names resolved`() {
        val created = createProfile(VALID_BODY)
        assertThat(created.statusCode.value()).isEqualTo(201)
        assertThat(created.headers.location).isNotNull()

        val stored = requireNotNull(created.body)
        assertThat(stored["goalLabel"]).isEqualTo("Kotlin + Spring Boot backend")
        assertThat(stored["minutesPerDay"]).isEqualTo(30)
        assertThat(namesOf(stored["skills"])).containsExactly("Kotlin")
        assertThat(namesOf(stored["targetSkills"])).contains("Spring Boot", "Java")

        val fetched = get(PROFILES_URL + "/" + stored["id"])
        assertThat(fetched.statusCode.value()).isEqualTo(200)
        assertThat(fetched.body).isEqualTo(stored)
    }

    @Test
    fun `unknown profile id gives a 404 problem`() {
        val response = get("$PROFILES_URL/${UUID.randomUUID()}")

        assertThat(response.statusCode.value()).isEqualTo(404)
        assertThat(requireNotNull(response.body)["title"]).isEqualTo("Profile not found")
    }

    @Test
    fun `unknown skill id is rejected end to end`() {
        val body =
            """{"goal":{"type":"STACK","label":"Backend","targetSkillIds":[9999],"minutesPerDay":30},""" +
                """"skills":[{"skillId":124,"level":3,"years":1.0}]}"""

        val response = createProfile(body)

        assertThat(response.statusCode.value()).isEqualTo(400)
        assertThat(requireNotNull(response.body)["title"]).isEqualTo("Unknown skill")
        assertThat(requireNotNull(response.body)["detail"].toString()).contains("9999")
    }

    @Test
    fun `duplicate skill ids are rejected end to end`() {
        val body =
            """{"goal":{"type":"STACK","label":"Backend","targetSkillIds":[80],"minutesPerDay":30},""" +
                """"skills":[{"skillId":124,"level":3,"years":1.0},{"skillId":124,"level":4,"years":2.0}]}"""

        val response = createProfile(body)

        assertThat(response.statusCode.value()).isEqualTo(400)
        assertThat(requireNotNull(response.body)["title"]).isEqualTo("Duplicate skill")
    }

    @Test
    fun `skill search filters case-insensitively and an empty query returns the whole taxonomy`() {
        val spring = skills("spring")
        val all = skills("")

        assertThat(spring).isNotEmpty
        assertThat(spring.map { it["name"] as String }).allMatch { it.contains("spring", ignoreCase = true) }
        assertThat(all).hasSizeGreaterThan(spring.size)
    }

    @Test
    fun `goal presets come from the catalog`() {
        val presets = goals()

        assertThat(presets).isNotEmpty
        assertThat(presets.map { it["type"] }).contains(GoalType.STACK.name)
    }

    private fun createProfile(body: String) =
        client
            .post()
            .uri(PROFILES_URL)
            .contentType(MediaType.APPLICATION_JSON)
            .body(body)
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

    private fun skills(query: String): JsonList = jsonList("/api/skills?q=$query")

    private fun goals(): JsonList = jsonList("/api/goals")

    private fun jsonList(url: String): JsonList =
        client
            .get()
            .uri(url)
            .retrieve()
            .body(LIST_OF_MAPS)
            .orEmpty()

    private fun namesOf(value: Any?): List<String> {
        val entries = value as? List<*> ?: emptyList<Any?>()
        return entries.map { (it as Map<*, *>)["name"] as String }
    }

    private companion object {
        const val PROFILES_URL = "/api/profiles"
        const val VALID_BODY =
            """{"goal":{"type":"STACK","label":"Kotlin + Spring Boot backend","targetSkillIds":[80,56],""" +
                """"minutesPerDay":30},"skills":[{"skillId":124,"level":3,"years":1.5}]}"""

        val MAP_TYPE: ParameterizedTypeReference<JsonObject> = object : ParameterizedTypeReference<JsonObject>() {}

        val LIST_OF_MAPS: ParameterizedTypeReference<JsonList> = object : ParameterizedTypeReference<JsonList>() {}

        /** Keeps 4xx and 5xx responses as responses so the tests can assert on them. */
        val IGNORE_ERRORS: RestClient.ResponseSpec.ErrorHandler = RestClient.ResponseSpec.ErrorHandler { _, _ -> }
    }
}
