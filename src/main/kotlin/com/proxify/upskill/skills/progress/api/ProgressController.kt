package com.proxify.upskill.skills.progress.api

import com.proxify.upskill.skills.path.PathService
import com.proxify.upskill.skills.path.api.PathResponse
import com.proxify.upskill.skills.progress.BlockedStep
import com.proxify.upskill.skills.progress.ProgressReport
import com.proxify.upskill.skills.progress.ProgressService
import org.springframework.http.MediaType
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import java.util.UUID

/**
 * Recording progress on a stored path and reading it back.
 *
 * The completion route nests the step under the path it belongs to, so a step id never has to mean
 * anything outside one profile and progress can only be recorded for a step the learner was given.
 * Completing is a POST with no body - it states that something happened - and repeating it is safe.
 */
@RestController
@RequestMapping("/api/profiles", produces = [MediaType.APPLICATION_JSON_VALUE])
class ProgressController(
    private val service: ProgressService,
    private val pathService: PathService,
) {
    /**
     * Marks one step DONE and returns the path it belongs to, statuses included.
     *
     * The path is the resource being modified, so it is what comes back: the caller sees its new
     * status without a second round trip, and an idempotent repeat returns the same path again.
     */
    @PostMapping("/{id}/path/steps/{stepId}/complete")
    fun complete(
        @PathVariable id: UUID,
        @PathVariable stepId: String,
    ): PathResponse = pathService.toResponse(service.complete(id, stepId))

    /** How far through the path this profile is, derived from the stored statuses. */
    @GetMapping("/{id}/progress")
    fun progress(
        @PathVariable id: UUID,
    ): ProgressResponse = service.report(id).toResponse()
}

internal fun ProgressReport.toResponse(): ProgressResponse =
    ProgressResponse(
        doneCount = doneCount,
        totalCount = totalCount,
        percent = percent,
        minutesDone = minutesDone,
        minutesRemaining = minutesRemaining,
        nextStep = nextStep,
        blockedSteps = blockedSteps.map(BlockedStep::toResponse),
        complete = complete,
    )

internal fun BlockedStep.toResponse(): BlockedStepResponse = BlockedStepResponse(stepId = stepId, blockedBy = blockedBy)
