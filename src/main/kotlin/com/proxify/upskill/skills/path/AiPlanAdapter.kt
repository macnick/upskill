package com.proxify.upskill.skills.path

import com.proxify.upskill.skills.catalog.StepCatalog
import com.proxify.upskill.skills.gap.GapResult
import com.proxify.upskill.skills.gap.GapStep
import com.proxify.upskill.skills.profile.SkillProfile

/**
 * Turns a model plan that passed every rule into a [PathPlan].
 *
 * Two decisions here are not the model's:
 *
 * - **Omissions are filled in.** The rules only forbid a plan from containing foreign work, so a
 *   valid plan may still leave missing steps out. Appending the leftovers to the model's order is
 *   tempting and wrong: a step that needs one of them would suddenly come before it. Putting every
 *   step - the model's and the leftovers - through the same topological sort keeps the sequence
 *   legal whatever the model did, while its ordering survives wherever the graph allows it.
 * - **Minutes come from the catalog.** The model's estimate is checked for sanity, but the numbers
 *   behind the totals, the day estimate and every later re-plan are the curated ones, so one step
 *   never costs two different amounts depending on who was asked.
 *
 * The same applies to a step the model teaches even though the gap analysis called it covered: it
 * stays in the schedule and disappears from the skipped list, because a response that both
 * schedules and skips a step contradicts itself on screen.
 */
internal object AiPlanAdapter {
    /** Builds the path plan for [valid]; [profile] only supplies the learning pace. */
    fun toPathPlan(
        valid: AiPlanValidationResult.Valid,
        gap: GapResult,
        profile: SkillProfile,
        catalog: StepCatalog,
    ): PathPlan {
        val scheduled =
            valid.plan.steps
                .orEmpty()
                .mapNotNull { it.stepId }
        val additions = valid.omittedStepIds
        val order = merge(scheduled = scheduled, additions = additions, catalog = catalog)
        val totalMinutes = order.sumOf { catalog.byId(it)?.estMinutes ?: 0 }

        return PathPlan(
            steps = order.map { step(stepId = it, additionIds = additions.toSet(), gap = gap, plan = valid.plan) },
            skipped = skippedOf(gap = gap, valid = valid, catalog = catalog),
            totalMinutes = totalMinutes,
            estimatedDays = daysNeeded(totalMinutes, profile.goal.minutesPerDay),
            source = PathSource.AI,
            notice = additionsNotice(additions.size),
        )
    }

    /**
     * Model order first, omissions after it, and the prerequisite graph has the final say.
     *
     * The desired positions only express a preference - "model steps in its order, then additions
     * in gap order" - and [PathOrder] turns that into something legal. A scheduled step whose
     * prerequisite is an omission moves behind it automatically, which is why there is no
     * insert-after-prerequisite special case here.
     */
    private fun merge(
        scheduled: List<String>,
        additions: List<String>,
        catalog: StepCatalog,
    ): List<String> {
        val desired = (scheduled + additions).distinct().withIndex().associate { (index, stepId) -> stepId to index }
        return PathOrder.order(
            ids = desired.keys,
            prerequisitesOf = { stepId -> catalog.byId(stepId)?.prerequisites.orEmpty() },
            desired = desired,
        )
    }

    /** Why a step is in the plan: the model's own words where it gave any, otherwise the gap's. */
    private fun step(
        stepId: String,
        additionIds: Set<String>,
        gap: GapResult,
        plan: AiPlan,
    ): PlannedStep {
        val added = stepId in additionIds
        val modelWhy =
            plan.steps
                .orEmpty()
                .firstOrNull { it.stepId == stepId }
                ?.why
                ?.takeIf(String::isNotBlank)
        // An inserted step never inherits the reason the model wrote for the step it replaced.
        val why = modelWhy?.takeUnless { added } ?: gapReason(gap, stepId)
        return PlannedStep(stepId = stepId, why = why, origin = if (added) StepOrigin.ADDED else StepOrigin.AI)
    }

    /** The gap analysis already explains every step it left for the planner; reuse its words. */
    private fun gapReason(
        gap: GapResult,
        stepId: String,
    ): String = (gap.missing + gap.known + gap.skippable).firstOrNull { it.stepId == stepId }?.reason ?: FALLBACK_WHY

    /**
     * Skipped steps: what the gap analysis cleared and the model did not schedule, in catalog
     * order, with the model's own skip reason where it gave one worth reading.
     */
    private fun skippedOf(
        gap: GapResult,
        valid: AiPlanValidationResult.Valid,
        catalog: StepCatalog,
    ): List<GapStep> {
        val scheduled =
            valid.plan.steps
                .orEmpty()
                .mapNotNull { it.stepId }
                .toSet()
        val modelReasons = modelSkipReasons(valid.plan)

        return (gap.known + gap.skippable)
            .filterNot { it.stepId in scheduled }
            .map { entry -> modelReasons[entry.stepId]?.let { entry.copy(reason = it) } ?: entry }
            .sortedBy { entry -> catalog.steps.indexOfFirst { it.id == entry.stepId } }
    }

    /** The model's own skip reasons, keyed by step id; blank ones are no reason at all. */
    private fun modelSkipReasons(plan: AiPlan): Map<String, String> =
        plan.skipped
            .orEmpty()
            .mapNotNull { skip -> skip.stepId?.let { id -> skip.reason?.takeIf(String::isNotBlank)?.let { id to it } } }
            .toMap()

    /**
     * Discloses that the plan on screen is not exactly what the model returned.
     *
     * The count is in the sentence on purpose: "3 steps were added" reassures the learner that the
     * path is still complete, where a vague note would read like a warning about it.
     */
    private fun additionsNotice(count: Int): String? =
        when (count) {
            0 -> null
            1 -> ADDED_ONE
            else -> "$count $ADDED_MANY"
        }

    private const val FALLBACK_WHY = "Needed for your goal"
    private const val ADDED_ONE = "1 step the AI left out was added automatically"
    private const val ADDED_MANY = "steps the AI left out were added automatically"
}
