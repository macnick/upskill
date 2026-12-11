package com.proxify.upskill.skills.progress

import com.proxify.upskill.skills.path.StepStatus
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

/**
 * Re-planning over HTTP against the real context, catalogs and H2 database.
 *
 * Asserts the parts only an end-to-end run can settle: that completed steps survive a re-plan in the
 * database and not just in memory, that the new pace persists so a later `GET` reports the same
 * numbers the re-plan returned, and that the day estimate is arithmetically consistent with the
 * minutes the same response lists.
 *
 * Uses [RestClient] and JSON-tree assertions for the reasons recorded in Decision D8.
 *
 * `upskill.llm.api-key=` pins the model off, as in PathApiIntegrationTest: a key exported in a
 * developer's shell must not turn these tests into real provider calls.
 */
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = ["upskill.llm.api-key="],
)
class ReplanApiIntegrationTest {
    @LocalServerPort
    private var port: Int = 0

    private lateinit var client: RestClient

    @BeforeEach
    fun connect() {
        client = RestClient.builder().baseUrl("http://localhost:$port").build()
    }

    @Test
    fun `a re-plan keeps completed steps, moves a short step to the front and explains itself`() {
        val profileId = createProfile()
        val generated = requireNotNull(post(pathUrl(profileId)).body)
        val firstStep = stepIdsOf(generated["steps"]).first()

        assertThat(complete(profileId, firstStep).statusCode.value()).isEqualTo(200)

        val response = post(replanUrl(profileId), """{"missedDays": 2, "newMinutesPerDay": 90}""")

        assertThat(response.statusCode.value()).isEqualTo(200)
        val replanned = requireNotNull(response.body)
        assertThat(replanned["minutesPerDay"]).isEqualTo(90)
        assertThat(replanned["replanNote"].toString()).isNotBlank

        val steps = entriesOf(replanned["steps"])
        assertThat(steps.first { it.string("stepId") == firstStep }.string("status"))
            .isEqualTo(StepStatus.DONE.name)
        assertThat(steps.map { it.string("stepId") })
            .containsExactlyInAnyOrderElementsOf(stepIdsOf(generated["steps"]))

        val remainingMinutes =
            steps.filter { it.string("status") != StepStatus.DONE.name }.sumOf { it["estMinutes"] as Int }
        assertThat(replanned["estimatedDays"]).isEqualTo(ceilDiv(remainingMinutes, NEW_PACE))

        val note = replanned["replanNote"].toString()
        assertThat(note).contains("$NEW_PACE minutes a day").contains("2 missed days")
    }

    @Test
    fun `the new pace and note persist, so a later read reports the same path`() {
        val profileId = createProfile()
        post(pathUrl(profileId))

        val replanned = requireNotNull(post(replanUrl(profileId), """{"missedDays": 1, "newMinutesPerDay": 20}""").body)

        assertThat(get(pathUrl(profileId)).body).isEqualTo(replanned)
    }

    @Test
    fun `a re-plan without a new pace keeps the pace the profile was built with`() {
        val profileId = createProfile()
        val generated = requireNotNull(post(pathUrl(profileId)).body)

        val replanned = requireNotNull(post(replanUrl(profileId), """{"missedDays": 4}""").body)

        assertThat(replanned["minutesPerDay"]).isEqualTo(generated["minutesPerDay"])
        assertThat(requireNotNull(replanned["replanNote"]).toString()).contains("Kept at 45 minutes a day")
    }

    @Test
    fun `nothing missed leaves the order alone and still records a note`() {
        val profileId = createProfile()
        val generated = requireNotNull(post(pathUrl(profileId)).body)

        val replanned = requireNotNull(post(replanUrl(profileId), """{"missedDays": 0}""").body)

        assertThat(stepIdsOf(replanned["steps"])).isEqualTo(stepIdsOf(generated["steps"]))
        assertThat(requireNotNull(replanned["replanNote"]).toString()).contains("Nothing was missed")
    }

    @Test
    fun `re-planning a profile with no path gives the shared path 404`() {
        val response = post(replanUrl(UUID.randomUUID().toString()), """{"missedDays": 1}""")

        assertThat(response.statusCode.value()).isEqualTo(404)
        assertThat(requireNotNull(response.body)["title"]).isEqualTo("Path not found")
    }

    @Test
    fun `an out-of-range pace is a validation error and changes nothing`() {
        val profileId = createProfile()
        val generated = requireNotNull(post(pathUrl(profileId)).body)

        val response = post(replanUrl(profileId), """{"missedDays": 1, "newMinutesPerDay": 900}""")

        assertThat(response.statusCode.value()).isEqualTo(400)
        assertThat(requireNotNull(response.body)["title"]).isEqualTo("Validation failed")
        assertThat(get(pathUrl(profileId)).body).isEqualTo(generated)
    }

    private fun createProfile(): String {
        val response =
            client
                .post()
                .uri(PROFILES_URL)
                .contentType(MediaType.APPLICATION_JSON)
                .body(PYTHON_DEV_BODY)
                .retrieve()
                .onStatus(HttpStatusCode::isError, IGNORE_ERRORS)
                .toEntity(MAP_TYPE)

        assertThat(response.statusCode.value()).isEqualTo(201)
        return requireNotNull(response.body)["id"] as String
    }

    private fun complete(
        profileId: String,
        stepId: String,
    ) = client
        .post()
        .uri("${pathUrl(profileId)}/steps/$stepId/complete")
        .retrieve()
        .onStatus(HttpStatusCode::isError, IGNORE_ERRORS)
        .toEntity(MAP_TYPE)

    private fun post(url: String) =
        client
            .post()
            .uri(url)
            .retrieve()
            .onStatus(HttpStatusCode::isError, IGNORE_ERRORS)
            .toEntity(MAP_TYPE)

    private fun post(
        url: String,
        body: String,
    ) = client
        .post()
        .uri(url)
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

    private fun stepIdsOf(value: Any?): List<String> = entriesOf(value).map { it.string("stepId") }

    /** Reads a JSON array of objects; `Map<*, *>` is reifiable, so no unchecked-cast warning. */
    private fun entriesOf(value: Any?): List<Map<*, *>> {
        val rows: List<*> = value as? List<*> ?: return emptyList()
        return rows.filterIsInstance<Map<*, *>>()
    }

    private fun Map<*, *>.string(key: String): String = this[key] as String

    private fun ceilDiv(
        value: Int,
        divisor: Int,
    ): Int = (value + divisor - 1) / divisor

    private companion object {
        const val PROFILES_URL = "/api/profiles"

        /** The pace this test re-plans to; also the divisor of the day estimate it checks. */
        const val NEW_PACE = 90

        fun pathUrl(profileId: String) = "$PROFILES_URL/$profileId/path"

        fun replanUrl(profileId: String) = "$PROFILES_URL/$profileId/replan"

        /** A confident Python developer aiming at Kotlin and Spring Boot at 45 minutes a day. */
        const val PYTHON_DEV_BODY =
            """{"goal":{"type":"STACK","label":"Kotlin + Spring Boot backend","targetSkillIds":[124,80],""" +
                """"minutesPerDay":45},"skills":[{"skillId":75,"level":4,"years":5.0}]}"""

        val MAP_TYPE: ParameterizedTypeReference<JsonObject> = object : ParameterizedTypeReference<JsonObject>() {}

        /** Keeps 4xx responses as responses so the tests can assert on them. */
        val IGNORE_ERRORS: RestClient.ResponseSpec.ErrorHandler = RestClient.ResponseSpec.ErrorHandler { _, _ -> }
    }
}
