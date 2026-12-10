package com.proxify.upskill.skills.path

import com.proxify.upskill.skills.catalog.StepCatalog
import com.proxify.upskill.skills.gap.GapAnalysisService
import com.proxify.upskill.skills.path.api.PathResponse
import com.proxify.upskill.skills.path.api.PathStepResponse
import com.proxify.upskill.skills.path.api.ResourceResponse
import com.proxify.upskill.skills.path.api.SkippedResponse
import com.proxify.upskill.skills.path.persistence.PathRepository
import com.proxify.upskill.skills.profile.ProfileService
import org.springframework.stereotype.Service
import java.time.Clock
import java.time.Instant
import java.util.UUID

/**
 * Generates and reads the learning path for a profile.
 *
 * A path is always derived - gap analysis, then planner - never edited in place, so it cannot drift
 * from the profile it came from. Only the deterministic planner is wired in today; [generate] is the
 * single place that will choose between planners once a model-planned path exists.
 */
@Service
class PathService(
    private val profileService: ProfileService,
    private val gapAnalysisService: GapAnalysisService,
    private val planner: FallbackPathPlanner,
    private val catalog: StepCatalog,
    private val repository: PathRepository,
    private val clock: Clock,
) {
    /**
     * Recomputes the path for [profileId], replacing any stored path.
     *
     * Every step starts as [StepStatus.TODO]: generating is not a resume operation, so progress on a
     * previous attempt is dropped rather than guessed at. The pace returns to the profile's own, since
     * a fresh plan is a fresh commitment - re-planning is what moves it. The gap analysis reasons are
     * indexed once so each step gets its own explanation without rescanning the result.
     */
    fun generate(profileId: UUID): StoredPath {
        val profile = profileService.get(profileId)
        val gap = gapAnalysisService.analyse(profile)
        val plan = planner.plan(gap, profile, catalog)
        val reasons = gap.missing.associate { it.stepId to it.reason }

        return repository.save(
            StoredPath(
                profileId = profileId,
                createdAt = Instant.now(clock),
                source = plan.source,
                totalMinutes = plan.totalMinutes,
                estimatedDays = plan.estimatedDays,
                minutesPerDay = profile.goal.minutesPerDay,
                replanNote = null,
                steps = plan.steps.map { scheduledStep(it, reasons) },
                skipped = plan.skipped.map { SkippedStep(stepId = it.stepId, reason = it.reason) },
            ),
        )
    }

    /** The stored path for [profileId], or [PathNotFoundException] if none has been generated. */
    fun get(profileId: UUID): StoredPath = repository.findById(profileId) ?: throw PathNotFoundException(profileId)

    /** Maps to the API shape, resolving each step's content from the catalog by id. */
    fun toResponse(path: StoredPath): PathResponse =
        PathResponse(
            profileId = path.profileId.toString(),
            createdAt = path.createdAt,
            source = path.source.name,
            totalMinutes = path.totalMinutes,
            estimatedDays = path.estimatedDays,
            steps = path.steps.map { stepResponse(it) },
            skipped = path.skipped.map { skippedResponse(it) },
            minutesPerDay = path.minutesPerDay,
            replanNote = path.replanNote,
        )

    private fun stepResponse(step: ScheduledStep): PathStepResponse {
        val known = catalog.byId(step.stepId)
        return PathStepResponse(
            stepId = step.stepId,
            title = known?.title ?: step.stepId,
            why = step.why,
            estMinutes = known?.estMinutes ?: 0,
            prerequisites = known?.prerequisites ?: emptyList(),
            resources = known?.resources?.map { ResourceResponse(it.title, it.url) } ?: emptyList(),
            status = step.status.name,
        )
    }

    private fun scheduledStep(
        stepId: String,
        reasons: Map<String, String>,
    ): ScheduledStep = ScheduledStep(stepId = stepId, why = reasons.getValue(stepId), status = StepStatus.TODO)

    private fun skippedResponse(skipped: SkippedStep): SkippedResponse =
        SkippedResponse(stepId = skipped.stepId, title = titleOf(skipped.stepId), reason = skipped.reason)

    private fun titleOf(stepId: String): String = catalog.byId(stepId)?.title ?: stepId
}
