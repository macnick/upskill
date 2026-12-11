package com.proxify.upskill.skills.path

import com.ninjasquad.springmockk.MockkBean
import com.proxify.upskill.skills.catalog.StepCatalog
import com.proxify.upskill.skills.gap.GapAnalysisService
import com.proxify.upskill.skills.llm.LlmClient
import com.proxify.upskill.skills.llm.LlmFailureKind
import com.proxify.upskill.skills.llm.LlmResult
import com.proxify.upskill.skills.profile.ProfileService
import io.mockk.every
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.core.ParameterizedTypeReference
import org.springframework.http.HttpStatusCode
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.client.RestClient
import java.util.UUID

private typealias JsonObject = Map<String, Any?>

/**
 * A model-planned path all the way out through HTTP and back from H2.
 *
 * [AiPathPlannerTest] proves the planner with its collaborators stubbed; this proves the one thing
 * that test cannot: that a model's plan is stored with its per-step origins and its notice, survives
 * the JSON column, and reaches the client unchanged. Only [LlmClient] is replaced, so the catalogs,
 * validator, repository and HTTP layer are the production ones.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class AiPathApiIntegrationTest {
    @MockkBean
    private lateinit var llm: LlmClient

    @Autowired
    private lateinit var profileService: ProfileService

    @Autowired
    private lateinit var gapAnalysis: GapAnalysisService

    @Autowired
    private lateinit var fallback: FallbackPathPlanner

    @Autowired
    private lateinit var catalog: StepCatalog

    @LocalServerPort
    private var port: Int = 0

    private lateinit var client: RestClient

    @BeforeEach
    fun connect() {
        client = RestClient.builder().baseUrl("http://localhost:$port").build()
    }

    @Test
    fun `a model plan reaches the client as source AI with every step tagged AI`() {
        // The deterministic order is a legal model answer and leaves nothing to add, which is the only
        // way to observe a path that carries no notice at all.
        val profileId = createProfile()
        val order = deterministicOrder(profileId)
        every { llm.complete(any(), any()) } returns LlmResult.Success(planJson(order))

        val body = requireNotNull(post(pathUrl(profileId)).body)

        assertThat(body["source"]).isEqualTo(PathSource.AI.name)
        assertThat(stepIdsOf(entriesOf(body["steps"]))).isEqualTo(order)
        assertThat(originsOf(entriesOf(body["steps"]))).allMatch { it == StepOrigin.AI.name }
        assertThat(body["notice"]).isNull()
    }

    @Test
    fun `steps the model dropped are scheduled back in, tagged ADDED, and disclosed in the notice`() {
        val profileId = createProfile()
        val order = deterministicOrder(profileId)
        every { llm.complete(any(), any()) } returns LlmResult.Success(planJson(order.take(2)))

        val body = requireNotNull(post(pathUrl(profileId)).body)
        val steps = entriesOf(body["steps"])

        assertThat(body["source"]).isEqualTo(PathSource.AI.name)
        assertThat(stepIdsOf(steps)).isEqualTo(order)
        assertThat(originsOf(steps).count { it == StepOrigin.ADDED.name }).isEqualTo(order.size - 2)
        assertThat(body["notice"].toString()).endsWith("were added automatically")
    }

    @Test
    fun `a model plan persists, so reading the path back gives the same body`() {
        val profileId = createProfile()
        every { llm.complete(any(), any()) } returns LlmResult.Success(planJson(deterministicOrder(profileId).take(3)))

        val generated = requireNotNull(post(pathUrl(profileId)).body)

        assertThat(get(pathUrl(profileId)).body).isEqualTo(generated)
    }

    @Test
    fun `when the model fails the path stays rule-based and says why`() {
        val profileId = createProfile()
        every { llm.complete(any(), any()) } returns LlmResult.Failure("Model is overloaded", LlmFailureKind.HTTP_ERROR)

        val body = requireNotNull(post(pathUrl(profileId)).body)

        assertThat(body["source"]).isEqualTo(PathSource.FALLBACK.name)
        assertThat(body["notice"].toString()).startsWith("AI planner unavailable, used rule-based plan: ")
        assertThat(originsOf(entriesOf(body["steps"]))).allMatch { it == StepOrigin.RULES.name }
    }

    /**
     * The two kinds of "something changed" stay separate: the notice says how the path was generated
     * and the replan note says what the re-plan did, so a reader never has to guess which change a
     * sentence refers to.
     */
    @Test
    fun `re-planning adds its own note without overwriting how the path was generated`() {
        val profileId = createProfile()
        val order = deterministicOrder(profileId)
        every { llm.complete(any(), any()) } returns LlmResult.Success(planJson(order.take(2)))

        val generated = requireNotNull(post(pathUrl(profileId)).body)
        val replanned = requireNotNull(post(replanUrl(profileId), REPLAN_BODY).body)

        assertThat(generated["notice"].toString()).endsWith("were added automatically")
        assertThat(replanned["notice"]).isEqualTo(generated["notice"])
        assertThat(replanned["replanNote"].toString()).isNotBlank
    }

    /**
     * The order the deterministic planner would choose for this profile. Any prefix of it is a legal
     * model answer, which keeps this test about plumbing rather than about whether a hand-written
     * order happens to respect the catalog's graph.
     */
    private fun deterministicOrder(profileId: String): List<String> {
        val profile = profileService.get(UUID.fromString(profileId))
        return fallback.plan(gapAnalysis.analyse(profile), profile, catalog).steps
    }

    private fun planJson(ids: List<String>): String =
        ids.joinToString(",", prefix = """{"steps":[""", postfix = "]}") {
            """{"stepId":"$it","why":"Chosen for you by the model."}"""
        }

    private fun createProfile(): String {
        val response = post(PROFILES_URL, PROFILE_BODY)

        assertThat(response.statusCode.value()).isEqualTo(201)
        return requireNotNull(response.body)["id"] as String
    }

    private fun post(url: String): ResponseEntity<JsonObject> = post(url, null)

    private fun post(
        url: String,
        body: String?,
    ): ResponseEntity<JsonObject> =
        client
            .post()
            .uri(url)
            .apply { body?.let { contentType(MediaType.APPLICATION_JSON).body(it) } }
            .retrieve()
            .onStatus(HttpStatusCode::isError) { _, _ -> }
            .toEntity(MAP_TYPE)

    private fun get(url: String): ResponseEntity<JsonObject> =
        client
            .get()
            .uri(url)
            .retrieve()
            .onStatus(HttpStatusCode::isError) { _, _ -> }
            .toEntity(MAP_TYPE)

    private fun stepIdsOf(rows: List<Map<*, *>>): List<String> = rows.map { it["stepId"] as String }

    private fun originsOf(rows: List<Map<*, *>>): List<String> = rows.map { it["origin"] as String }

    private fun entriesOf(value: Any?): List<Map<*, *>> {
        val rows: List<*> = value as? List<*> ?: return emptyList()
        return rows.filterIsInstance<Map<*, *>>()
    }

    private companion object {
        const val PROFILES_URL = "/api/profiles"
        const val REPLAN_BODY = """{"missedDays": 1, "newMinutesPerDay": 20}"""

        fun pathUrl(profileId: String) = "$PROFILES_URL/$profileId/path"

        fun replanUrl(profileId: String) = "$PROFILES_URL/$profileId/replan"

        /** A confident Python developer: some steps covered, plenty still missing. */
        const val PROFILE_BODY =
            """{"goal":{"type":"STACK","label":"Kotlin + Spring Boot backend","targetSkillIds":[124,80],""" +
                """"minutesPerDay":45},"skills":[{"skillId":75,"level":4,"years":5.0}]}"""

        val MAP_TYPE: ParameterizedTypeReference<JsonObject> = object : ParameterizedTypeReference<JsonObject>() {}
    }
}
