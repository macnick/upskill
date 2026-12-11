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
import com.proxify.upskill.skills.progress.BlockedStep
import com.proxify.upskill.skills.progress.PrerequisitesIncompleteException
import com.proxify.upskill.skills.progress.ProgressReport
import com.proxify.upskill.skills.progress.ProgressService
import com.proxify.upskill.skills.progress.StepNotFoundException
import io.mockk.every
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import java.time.Instant
import java.util.UUID

/**
 * The HTTP contract of the progress endpoints: which status code, which fields.
 *
 * The status codes are the point. A service can refuse a completion for exactly the right reason and
 * still be useless to a client if the advice turns both refusals into the same 400, so each failure
 * mode is asserted here as an HTTP response rather than as an exception.
 */
@WebMvcTest(ProgressController::class)
class ProgressApiWebMvcTest {
    @Autowired
    private lateinit var mockMvc: MockMvc

    @MockkBean
    private lateinit var service: ProgressService

    @MockkBean
    private lateinit var pathService: PathService

    @Test
    fun `progress reports counts, minutes, the next step and what is blocked`() {
        every { service.report(PROFILE_ID) } returns IN_PROGRESS

        mockMvc
            .perform(get("/api/profiles/$PROFILE_ID/progress"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.doneCount").value(3))
            .andExpect(jsonPath("$.totalCount").value(9))
            .andExpect(jsonPath("$.percent").value(33))
            .andExpect(jsonPath("$.minutesDone").value(60))
            .andExpect(jsonPath("$.minutesRemaining").value(210))
            .andExpect(jsonPath("$.nextStep").value("kotlin-null-safety"))
            .andExpect(jsonPath("$.blockedSteps[0].stepId").value("kotlin-control-flow"))
            .andExpect(jsonPath("$.blockedSteps[0].blockedBy[0]").value("kotlin-null-safety"))
            .andExpect(jsonPath("$.complete").value(false))
    }

    @Test
    fun `a finished path reports no next step and complete true`() {
        every { service.report(PROFILE_ID) } returns FINISHED

        mockMvc
            .perform(get("/api/profiles/$PROFILE_ID/progress"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.nextStep").doesNotExist())
            .andExpect(jsonPath("$.complete").value(true))
            .andExpect(jsonPath("$.blockedSteps").isArray)
    }

    @Test
    fun `completing a step returns the path with that step DONE`() {
        every { service.complete(PROFILE_ID, STEP_ID) } returns COMPLETED_PATH
        every { pathService.toResponse(COMPLETED_PATH) } returns COMPLETED_RESPONSE

        mockMvc
            .perform(post("/api/profiles/$PROFILE_ID/path/steps/$STEP_ID/complete"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.steps[0].stepId").value(STEP_ID))
            .andExpect(jsonPath("$.steps[0].status").value(StepStatus.DONE.name))
    }

    @Test
    fun `a step that is not on the path gives a 404 problem naming it`() {
        every { service.complete(PROFILE_ID, STEP_ID) } throws StepNotFoundException(PROFILE_ID, STEP_ID)

        mockMvc
            .perform(post("/api/profiles/$PROFILE_ID/path/steps/$STEP_ID/complete"))
            .andExpect(status().isNotFound)
            .andExpect(jsonPath("$.title").value("Step not found"))
            .andExpect(jsonPath("$.stepId").value(STEP_ID))
            .andExpect(jsonPath("$.profileId").value(PROFILE_ID.toString()))
    }

    @Test
    fun `a step with unfinished prerequisites gives a 409 problem naming what is pending`() {
        every { service.complete(PROFILE_ID, STEP_ID) } throws
            PrerequisitesIncompleteException(PROFILE_ID, STEP_ID, listOf("kotlin-values-and-types"))

        mockMvc
            .perform(post("/api/profiles/$PROFILE_ID/path/steps/$STEP_ID/complete"))
            .andExpect(status().isConflict)
            .andExpect(jsonPath("$.title").value("Prerequisites not complete"))
            .andExpect(jsonPath("$.stepId").value(STEP_ID))
            .andExpect(jsonPath("$.pendingStepIds[0]").value("kotlin-values-and-types"))
    }

    @Test
    fun `a profile with no path yet gives the shared path not-found problem`() {
        every { service.report(PROFILE_ID) } throws PathNotFoundException(PROFILE_ID)

        mockMvc
            .perform(get("/api/profiles/$PROFILE_ID/progress"))
            .andExpect(status().isNotFound)
            .andExpect(jsonPath("$.title").value("Path not found"))
    }
}

private const val STEP_ID = "kotlin-project-setup"

private val CREATED_AT: Instant = Instant.parse("2025-01-01T00:00:00Z")

private val PROFILE_ID: UUID = UUID.fromString("6a2c4e8f-1b3d-4a5c-8e7f-9d0c1b2a3f4e")

private val STEP = ScheduledStep(STEP_ID, "You have no Kotlin skill at level 3 or above.", StepStatus.DONE)

/** The path as it reads after [STEP] is completed, plus the response the controller maps it to. */
private val COMPLETED_PATH: StoredPath =
    StoredPath(
        profileId = PROFILE_ID,
        createdAt = CREATED_AT,
        source = PathSource.FALLBACK,
        totalMinutes = 60,
        estimatedDays = 2,
        minutesPerDay = 30,
        replanNote = null,
        steps = listOf(STEP),
        skipped = emptyList(),
    )

private val COMPLETED_RESPONSE: PathResponse =
    PathResponse(
        profileId = PROFILE_ID.toString(),
        createdAt = CREATED_AT,
        source = PathSource.FALLBACK.name,
        totalMinutes = 60,
        estimatedDays = 2,
        steps =
            listOf(
                PathStepResponse(
                    stepId = STEP_ID,
                    title = "Kotlin project setup",
                    why = STEP.why,
                    estMinutes = 60,
                    prerequisites = emptyList(),
                    resources = emptyList(),
                    status = StepStatus.DONE.name,
                    origin = StepOrigin.RULES.name,
                ),
            ),
        skipped = emptyList(),
        minutesPerDay = 30,
        replanNote = null,
        notice = null,
    )

private val IN_PROGRESS =
    ProgressReport(
        doneCount = 3,
        totalCount = 9,
        percent = 33,
        minutesDone = 60,
        minutesRemaining = 210,
        nextStep = "kotlin-null-safety",
        blockedSteps = listOf(BlockedStep("kotlin-control-flow", listOf("kotlin-null-safety"))),
        complete = false,
    )

private val FINISHED =
    ProgressReport(
        doneCount = 2,
        totalCount = 2,
        percent = 100,
        minutesDone = 50,
        minutesRemaining = 0,
        nextStep = null,
        blockedSteps = emptyList(),
        complete = true,
    )
