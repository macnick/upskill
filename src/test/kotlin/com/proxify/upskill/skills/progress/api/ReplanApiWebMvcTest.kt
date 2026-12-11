package com.proxify.upskill.skills.progress.api

import com.ninjasquad.springmockk.MockkBean
import com.proxify.upskill.skills.path.PathNotFoundException
import com.proxify.upskill.skills.path.PathService
import com.proxify.upskill.skills.path.PathSource
import com.proxify.upskill.skills.path.ScheduledStep
import com.proxify.upskill.skills.path.StepOrigin
import com.proxify.upskill.skills.path.StepStatus
import com.proxify.upskill.skills.path.StoredPath
import com.proxify.upskill.skills.path.api.PathResponse
import com.proxify.upskill.skills.path.api.PathStepResponse
import com.proxify.upskill.skills.progress.ReplanService
import io.mockk.every
import io.mockk.verify
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import java.time.Instant
import java.util.UUID

/**
 * The HTTP contract of `POST /api/profiles/{id}/replan`: which body is accepted, what comes back, and
 * which refusals map to which status.
 *
 * The service is mocked, so the re-planning rules are not re-tested here - only that a request reaches
 * it with the pace the client sent (or null when the client sent none) and that the re-planned path is
 * what the caller reads.
 */
@WebMvcTest(ReplanController::class)
class ReplanApiWebMvcTest {
    @Autowired
    private lateinit var mockMvc: MockMvc

    @MockkBean
    private lateinit var service: ReplanService

    @MockkBean
    private lateinit var pathService: PathService

    @Test
    fun `re-planning returns the path with its new pace and note`() {
        every { service.replan(PROFILE_ID, 3, 90) } returns REPLANNED_PATH
        every { pathService.toResponse(REPLANNED_PATH) } returns REPLANNED_RESPONSE

        mockMvc
            .perform(postReplan("""{"missedDays": 3, "newMinutesPerDay": 90}"""))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.minutesPerDay").value(90))
            .andExpect(jsonPath("$.estimatedDays").value(2))
            .andExpect(jsonPath("$.replanNote").value(NOTE))
            .andExpect(jsonPath("$.steps[0].stepId").value(QUICK))
            .andExpect(jsonPath("$.steps[0].status").value(StepStatus.TODO.name))
            .andExpect(jsonPath("$.steps[1].stepId").value(FIRST))
            .andExpect(jsonPath("$.steps[1].status").value(StepStatus.DONE.name))
    }

    @Test
    fun `omitting the new pace reaches the service as null`() {
        every { service.replan(PROFILE_ID, 2, null) } returns REPLANNED_PATH
        every { pathService.toResponse(any()) } returns REPLANNED_RESPONSE

        mockMvc
            .perform(postReplan("""{"missedDays": 2}"""))
            .andExpect(status().isOk)

        verify(exactly = 1) { service.replan(PROFILE_ID, 2, null) }
    }

    @Test
    fun `an explicit null pace means the same pace as before`() {
        every { service.replan(PROFILE_ID, 0, null) } returns REPLANNED_PATH
        every { pathService.toResponse(any()) } returns REPLANNED_RESPONSE

        mockMvc
            .perform(postReplan("""{"missedDays": 0, "newMinutesPerDay": null}"""))
            .andExpect(status().isOk)

        verify(exactly = 1) { service.replan(PROFILE_ID, 0, null) }
    }

    @Test
    fun `a path with no re-plan yet reports a null note`() {
        every { service.replan(PROFILE_ID, 0, null) } returns FRESH_PATH
        every { pathService.toResponse(FRESH_PATH) } returns REPLANNED_RESPONSE.copy(replanNote = null)

        mockMvc
            .perform(postReplan("""{"missedDays": 0}"""))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.replanNote").doesNotExist())
    }

    @Test
    fun `a profile with no path yet gives the shared path not-found problem`() {
        every { service.replan(PROFILE_ID, 1, null) } throws PathNotFoundException(PROFILE_ID)

        mockMvc
            .perform(postReplan("""{"missedDays": 1}"""))
            .andExpect(status().isNotFound)
            .andExpect(jsonPath("$.title").value("Path not found"))
    }

    /**
     * Omitting `missedDays` altogether is a binding failure, not a constraint violation: the field is
     * required and non-null, so the body cannot be read at all. Same 400, different title - the shape
     * the profile endpoint already documents.
     */
    @Test
    fun `a missing missedDays is refused as an unreadable body`() {
        mockMvc
            .perform(postReplan("""{"newMinutesPerDay": 30}"""))
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.title").value("Malformed request body"))
    }

    @Test
    fun `negative missed days is a validation error`() {
        mockMvc
            .perform(postReplan("""{"missedDays": -1}"""))
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.errors[0].field").value("missedDays"))
    }

    @Test
    fun `a pace outside the agreed bounds is a validation error naming the pace`() {
        listOf("0", "481").forEach { pace ->
            mockMvc
                .perform(postReplan("""{"missedDays": 1, "newMinutesPerDay": $pace}"""))
                .andExpect(status().isBadRequest)
                .andExpect(jsonPath("$.errors[0].field").value("newMinutesPerDay"))
        }
        verify(exactly = 0) { service.replan(any(), any(), any()) }
    }

    private fun postReplan(body: String) =
        post("/api/profiles/$PROFILE_ID/replan")
            .contentType(MediaType.APPLICATION_JSON)
            .content(body)
}

private const val FIRST = "kotlin-project-setup"
private const val QUICK = "gradle-kotlin-dsl-basics"
private const val NOTE = "Pace changed from 45 to 90 minutes a day. 3 steps and 120 minutes left, about 2 days."

private val CREATED_AT: Instant = Instant.parse("2025-01-01T00:00:00Z")

private val PROFILE_ID: UUID = UUID.fromString("6a2c4e8f-1b3d-4a5c-8e7f-9d0c1b2a3f4e")

/** The path as it reads after a re-plan: the quick step moved in front, the finished one still DONE. */
private val REPLANNED_PATH: StoredPath =
    StoredPath(
        profileId = PROFILE_ID,
        createdAt = CREATED_AT,
        source = PathSource.FALLBACK,
        totalMinutes = 165,
        estimatedDays = 2,
        minutesPerDay = 90,
        replanNote = NOTE,
        notice = null,
        steps =
            listOf(
                ScheduledStep(QUICK, "Required next because a is done.", StepStatus.TODO),
                ScheduledStep(FIRST, "You have no Kotlin skill at level 3 or above.", StepStatus.DONE),
            ),
        skipped = emptyList(),
    )

/** A path that has never been re-planned: original pace, no note. */
private val FRESH_PATH: StoredPath = REPLANNED_PATH.copy(minutesPerDay = 45, estimatedDays = 4, replanNote = null)

private val REPLANNED_RESPONSE: PathResponse =
    PathResponse(
        profileId = PROFILE_ID.toString(),
        createdAt = CREATED_AT,
        source = PathSource.FALLBACK.name,
        totalMinutes = 165,
        estimatedDays = 2,
        minutesPerDay = 90,
        replanNote = NOTE,
        notice = null,
        steps =
            listOf(
                PathStepResponse(
                    stepId = QUICK,
                    title = "Gradle Kotlin DSL basics",
                    why = "Required next because a is done.",
                    estMinutes = 45,
                    prerequisites = emptyList(),
                    resources = emptyList(),
                    status = StepStatus.TODO.name,
                    origin = StepOrigin.RULES.name,
                ),
                PathStepResponse(
                    stepId = FIRST,
                    title = "Kotlin project setup",
                    why = "You have no Kotlin skill at level 3 or above.",
                    estMinutes = 60,
                    prerequisites = emptyList(),
                    resources = emptyList(),
                    status = StepStatus.DONE.name,
                    origin = StepOrigin.RULES.name,
                ),
            ),
        skipped = emptyList(),
    )
