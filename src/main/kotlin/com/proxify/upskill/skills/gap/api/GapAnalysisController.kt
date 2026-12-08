package com.proxify.upskill.skills.gap.api

import com.proxify.upskill.skills.gap.GapAnalysisService
import com.proxify.upskill.skills.gap.GapResult
import com.proxify.upskill.skills.gap.GapStep
import com.proxify.upskill.skills.profile.ProfileService
import org.springframework.http.MediaType
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import java.util.UUID

/**
 * Static gap analysis for a stored profile.
 *
 * Read-only: the result is recomputed from the profile, the taxonomy and the step catalog on every
 * call, so nothing is persisted and it always matches the current profile and catalog files.
 */
@RestController
@RequestMapping("/api/profiles", produces = [MediaType.APPLICATION_JSON_VALUE])
class GapAnalysisController(
    private val profileService: ProfileService,
    private val gapAnalysisService: GapAnalysisService,
) {
    @GetMapping("/{id}/gaps")
    fun gaps(
        @PathVariable id: UUID,
    ): GapResponse =
        gapAnalysisService
            .analyse(profileService.get(id))
            .toResponse()
}

data class GapResponse(
    val required: List<GapStepResponse>,
    val known: List<GapStepResponse>,
    val skippable: List<GapStepResponse>,
    val missing: List<GapStepResponse>,
)

data class GapStepResponse(
    val stepId: String,
    val reason: String,
)

internal fun GapResult.toResponse(): GapResponse =
    GapResponse(
        required = required.map(GapStep::toResponse),
        known = known.map(GapStep::toResponse),
        skippable = skippable.map(GapStep::toResponse),
        missing = missing.map(GapStep::toResponse),
    )

internal fun GapStep.toResponse(): GapStepResponse = GapStepResponse(stepId = stepId, reason = reason)
