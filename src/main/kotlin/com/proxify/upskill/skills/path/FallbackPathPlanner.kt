package com.proxify.upskill.skills.path

import com.proxify.upskill.skills.catalog.LearningStep
import com.proxify.upskill.skills.catalog.StepCatalog
import com.proxify.upskill.skills.gap.GapResult
import com.proxify.upskill.skills.gap.GapStep
import com.proxify.upskill.skills.profile.SkillProfile
import org.springframework.stereotype.Component

/**
 * Orders the missing steps into a sequence a learner can actually follow.
 *
 * "Fallback" because it needs no model: the filter is the gap analysis, the order is the
 * prerequisite graph, and the cost is the catalog's own minute estimates. That makes it a useful
 * answer at any hour and a fair baseline to compare a model-planned path against.
 *
 * [plan] is pure - the same gap result, profile and catalog produce an equal [LearningPath] - so it
 * is directly testable and safe to call per request.
 */
@Component
class FallbackPathPlanner {
    /**
     * Builds the path for [gap] at the pace [profile] commits to.
     *
     * Only `missing` steps are scheduled. A prerequisite constrains the order only when it is
     * itself missing: a step the learner knows, one the catalog lets them skip, and one the goal
     * never asked for all count as satisfied. Keeping only missing-to-missing edges cannot create a
     * cycle, so the sort always terminates.
     */
    fun plan(
        gap: GapResult,
        profile: SkillProfile,
        catalog: StepCatalog,
    ): LearningPath {
        val position = catalog.steps.withIndex().associate { (index, step) -> step.id to index }
        val missing = gap.missing.distinctBy(GapStep::stepId).map { stepOrThrow(catalog, it.stepId) }
        val missingIds = missing.map(LearningStep::id).toSet()
        val totalMinutes = missing.sumOf(LearningStep::estMinutes)

        return LearningPath(
            steps =
                PathOrder.order(
                    ids = missingIds,
                    prerequisitesOf = { id -> catalog.byId(id)?.prerequisites.orEmpty() },
                    desired = position,
                ),
            totalMinutes = totalMinutes,
            estimatedDays = daysNeeded(totalMinutes, profile.goal.minutesPerDay),
            source = PathSource.FALLBACK,
            skipped = skippedSteps(gap, position),
        )
    }

    private fun stepOrThrow(
        catalog: StepCatalog,
        id: String,
    ): LearningStep = checkNotNull(catalog.byId(id)) { "Gap analysis referenced unknown step '$id'" }

    /**
     * Steps the learner does not have to do, in catalog order, keeping the reasons the gap analysis
     * produced so a UI can explain each skip without rejoining with the catalog.
     */
    private fun skippedSteps(
        gap: GapResult,
        position: Map<String, Int>,
    ): List<GapStep> = (gap.known + gap.skippable).sortedBy { position.getValue(it.stepId) }
}
