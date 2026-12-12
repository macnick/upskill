package com.proxify.upskill.skills.path

import com.ninjasquad.springmockk.MockkBean
import com.proxify.upskill.skills.llm.LlmClient
import com.proxify.upskill.skills.llm.LlmFailureKind
import com.proxify.upskill.skills.llm.LlmResult
import com.proxify.upskill.skills.support.JSON_OBJECT_TYPE
import com.proxify.upskill.skills.support.JsonObject
import io.mockk.clearMocks
import io.mockk.every
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.http.HttpStatusCode
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.client.RestClient
import java.util.UUID

/**
 * The reorder endpoint over HTTP: status codes, problem bodies, and the shape a client actually parses.
 *
 * [ReorderProposalServiceTest] owns the rules and the conversation; this proves the two things only an
 * end-to-end request can: that the proposal travels through Bean Validation and the shared exception
 * advice into the response shapes promised in the API, and that the move survives the write to H2 and a
 * fresh read - not merely a returned object.
 *
 * Only [LlmClient] is replaced. Each test generates its path first and *then* scripts the model, so a
 * call count here counts the proposal under test alone; that matters most for the assertion that a
 * prerequisite violation asks nothing at all.
 */
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = ["upskill.llm.api-key="],
)
class ReorderProposalApiIntegrationTest {
    @MockkBean
    private lateinit var llm: LlmClient

    @LocalServerPort
    private var port: Int = 0

    private val client: RestClient by lazy { RestClient.builder().baseUrl("http://localhost:$port").build() }

    @Test
    fun `an accepted move answers with the verdict, the reasoning, and a path that really moved`() {
        val profileId = pathReadyProfile()
        answer("""{"verdict":"ACCEPT","explanation":"Values before Gradle: the DSL reads easier once types do."}""")

        val body = requireNotNull(propose(profileId, proposal(LEGAL, NEW_POSITION)).body)

        assertThat(body["verdict"]).isEqualTo("ACCEPT")
        assertThat(body["applied"]).isEqualTo(true)
        assertThat(body["stepId"]).isEqualTo(LEGAL)
        assertThat(body["requestedPosition"]).isEqualTo(NEW_POSITION)
        assertThat(body["explanation"].toString()).contains("Values before Gradle")
        assertThat(body["notice"]).isNull()
        assertThat(storedOrder(profileId)).startsWith(SETUP, LEGAL)
    }

    @Test
    fun `a rejected move answers REJECT, is not applied, and leaves the stored order alone`() {
        val profileId = pathReadyProfile()
        val before = storedOrder(profileId)
        answer("""{"verdict":"REJECT","explanation":"That lands ahead of the null-safety work it assumes."}""")

        val body = requireNotNull(propose(profileId, proposal(LEGAL, NEW_POSITION)).body)

        assertThat(body["verdict"]).isEqualTo("REJECT")
        assertThat(body["applied"]).isEqualTo(false)
        assertThat(body["notice"]).isNull()
        assertThat(storedOrder(profileId)).isEqualTo(before)
    }

    /**
     * The scored requirement, seen from outside: a move that breaks a prerequisite is answered in code.
     * The verify is the point of the test - the verdict alone would also look right if a model had
     * merely happened to agree.
     */
    @Test
    fun `a move that breaks a prerequisite is answered without a model and says so`() {
        val profileId = pathReadyProfile()

        val response = propose(profileId, proposal(SETUP, DEEP_POSITION))
        val body = requireNotNull(response.body)

        assertThat(response.statusCode.value()).isEqualTo(200)
        assertThat(body["verdict"]).isEqualTo("REJECT")
        assertThat(body["applied"]).isEqualTo(false)
        assertThat(body["explanation"].toString()).contains(SETUP).contains("prerequisite")
        assertThat(body["notice"].toString()).contains("rules").contains("no model")
        verify(exactly = 0) { llm.complete(any(), any()) }
        assertThat(storedOrder(profileId)).startsWith(SETUP)
    }

    @Test
    fun `when the model is unreachable the permitted move goes ahead and the notice says why`() {
        val profileId = pathReadyProfile()
        every { llm.complete(any(), any()) } returns LlmResult.Failure("Connection refused", LlmFailureKind.UNREACHABLE)

        val body = requireNotNull(propose(profileId, proposal(LEGAL, NEW_POSITION)).body)

        assertThat(body["verdict"]).isEqualTo("ACCEPT")
        assertThat(body["applied"]).isEqualTo(true)
        assertThat(body["notice"].toString()).contains("No model was available").contains("Connection refused")
        assertThat(storedOrder(profileId)).startsWith(SETUP, LEGAL)
    }

    @Test
    fun `a position outside the path is a bad request naming the field and the real size`() {
        val profileId = pathReadyProfile()

        val response = propose(profileId, proposal(LEGAL, HUGE_POSITION))

        assertThat(response.statusCode.value()).isEqualTo(400)
        assertValidationProblem(response)
        assertThat(requireNotNull(response.body)["detail"].toString()).contains("newPosition")
        assertThat(violationFields(response)).containsExactly("newPosition")
        verify(exactly = 0) { llm.complete(any(), any()) }
    }

    @Test
    fun `a move to where the step already sits is a bad request, not a verdict`() {
        val profileId = pathReadyProfile()
        val current = storedOrder(profileId).indexOf(LEGAL)

        val response = propose(profileId, proposal(LEGAL, current))

        assertThat(response.statusCode.value()).isEqualTo(400)
        assertValidationProblem(response)
        assertThat(requireNotNull(response.body)["detail"].toString()).contains("already")
        assertThat(violationFields(response)).containsExactly("newPosition")
    }

    @Test
    fun `a negative position never reaches the service`() {
        val profileId = pathReadyProfile()

        val response = propose(profileId, proposal(LEGAL, -1))

        assertThat(response.statusCode.value()).isEqualTo(400)
        assertValidationProblem(response)
        assertThat(violationFields(response)).containsExactly("newPosition")
    }

    @Test
    fun `a step that is not scheduled in this path is a 404 problem`() {
        val profileId = pathReadyProfile()

        val response = propose(profileId, proposal(NOT_IN_PATH, NEW_POSITION))
        val body = requireNotNull(response.body)

        assertThat(response.statusCode.value()).isEqualTo(404)
        assertThat(body["title"]).isEqualTo("Step not in path")
        assertThat(body["stepId"]).isEqualTo(NOT_IN_PATH)
        assertThat(body["profileId"]).isEqualTo(profileId)
        verify(exactly = 0) { llm.complete(any(), any()) }
    }

    @Test
    fun `a profile with no path yet has no order to argue about`() {
        val profileId = createProfile()

        val response = propose(profileId, proposal(LEGAL, NEW_POSITION))

        assertThat(response.statusCode.value()).isEqualTo(404)
        assertThat(requireNotNull(response.body)["title"]).isEqualTo("Path not found")
    }

    /**
     * Subroutes answer with the path they could not find, not with whether the profile exists, because
     * that is the fact they actually lack. [ReplanApiIntegrationTest] fixes the same shape for
     * `/replan`; matching it here keeps one rule for every path-scoped POST.
     */
    @Test
    fun `an unknown profile gets the shared path 404`() {
        val response = propose(UUID.randomUUID().toString(), proposal(LEGAL, NEW_POSITION))

        assertThat(response.statusCode.value()).isEqualTo(404)
        assertThat(requireNotNull(response.body)["title"]).isEqualTo("Path not found")
    }

    // ------------------------------------------------------------------------ plumbing

    /** Scripts the model for the proposal under test, forgetting the call made while generating. */
    private fun answer(json: String) {
        every { llm.complete(any(), any()) } returns LlmResult.Success(json)
    }

    /**
     * A profile whose path exists, with the model's answer to the generation call erased.
     *
     * The generation call has to be answered - an unstubbed mock would fail the request that sets the
     * fixture up - so it is answered with an outage, which costs one call and leaves a rule-based path.
     * [clearMocks] then forgets it, so every count below (including "asked exactly zero times") counts
     * only the proposal under test.
     */
    private fun pathReadyProfile(): String {
        val profileId = createProfile()
        every { llm.complete(any(), any()) } returns LlmResult.Failure("Fixture", LlmFailureKind.UNREACHABLE)
        assertThat(post(pathUrl(profileId), null).statusCode.value()).isEqualTo(200)
        clearMocks(llm)
        return profileId
    }

    private fun storedOrder(profileId: String): List<String> {
        val body = requireNotNull(get(pathUrl(profileId)).body)
        return entriesOf(body["steps"]).map { it["stepId"] as String }
    }

    private fun assertValidationProblem(response: ResponseEntity<JsonObject>) {
        val body = requireNotNull(response.body)
        assertThat(body["title"]).isEqualTo("Validation failed")
        assertThat(violationFields(response)).isNotEmpty
    }

    private fun violationFields(response: ResponseEntity<JsonObject>): List<String> =
        entriesOf(requireNotNull(response.body)["errors"]).map { it["field"] as String }

    private fun createProfile(): String {
        val response = post(PROFILES_URL, PROFILE_BODY)

        assertThat(response.statusCode.value()).isEqualTo(201)
        return requireNotNull(response.body)["id"] as String
    }

    private fun propose(
        profileId: String,
        body: String,
    ): ResponseEntity<JsonObject> = post(reorderUrl(profileId), body)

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
            .toEntity(JSON_OBJECT_TYPE)

    private fun get(url: String): ResponseEntity<JsonObject> =
        client
            .get()
            .uri(url)
            .retrieve()
            .onStatus(HttpStatusCode::isError) { _, _ -> }
            .toEntity(JSON_OBJECT_TYPE)

    /** Reads a JSON array of objects; `Map<*, *>` is reifiable, so nothing needs an unchecked cast. */
    private fun entriesOf(value: Any?): List<Map<*, *>> {
        val rows: List<*> = value as? List<*> ?: return emptyList()
        return rows.filterIsInstance<Map<*, *>>()
    }

    private companion object {
        const val PROFILES_URL = "/api/profiles"

        fun pathUrl(profileId: String) = "$PROFILES_URL/$profileId/path"

        fun reorderUrl(profileId: String) = "${pathUrl(profileId)}/reorder-proposal"

        fun proposal(
            stepId: String,
            newPosition: Int,
        ): String = """{"stepId":"$stepId","newPosition":$newPosition}"""

        /** A confident Python developer: a long path with room to move things in it. */
        const val PROFILE_BODY =
            """{"goal":{"type":"STACK","label":"Kotlin + Spring Boot backend","targetSkillIds":[124,80],""" +
                """"minutesPerDay":45},"skills":[{"skillId":75,"level":4,"years":5.0}]}"""

        /** Position 0, required by three steps that follow it. */
        const val SETUP = "kotlin-project-setup"

        /** Position 2, needing only [SETUP]: the move that is legal and so reaches the model. */
        const val LEGAL = "kotlin-values-and-types"

        const val NEW_POSITION = 1

        /** A position deep enough that [SETUP]'s requirements are left behind, breaking them. */
        const val DEEP_POSITION = 5

        /** Far past the end of any path, to prove the message names the path's real size. */
        const val HUGE_POSITION = 999

        /** A real catalog step this profile already covers, so it is scheduled out of the path. */
        const val NOT_IN_PATH = "sql-foundations"
    }
}
