package com.proxify.upskill.skills.path

import com.proxify.upskill.skills.gap.GapResult
import com.proxify.upskill.skills.gap.GapStep

/**
 * A finished plan: what to do, in what order, who decided it, and what the learner should be told.
 *
 * Both planners produce one, which is what lets [PathService] store a model-planned path and a
 * rule-planned path with the same code. It is deliberately close to [LearningPath] but not the
 * same type: a model's plan carries a per-step [PlannedStep.why] and a per-step
 * [PlannedStep.origin], and neither of those has a home in the id-only step list of
 * [LearningPath].
 *
 * [notice] is the disclosure that belongs to this generation - why a model was not used, or why the
 * plan on screen is not exactly what a model returned - and is null when nothing needs explaining.
 * [totalMinutes] and [estimatedDays] always come from the catalog's own estimates, never from a
 * model's, so the numbers a learner plans their week around are the same numbers a re-plan will use.
 */
data class PathPlan(
    val steps: List<PlannedStep>,
    val skipped: List<GapStep>,
    val totalMinutes: Int,
    val estimatedDays: Int,
    val source: PathSource,
    val notice: String? = null,
) {
    init {
        val ids = steps.map(PlannedStep::stepId)
        require(ids.distinct().size == ids.size) { "Path plan contains duplicate steps" }
        require(notice == null || notice.isNotBlank()) { "A plan notice must explain itself or be absent" }
    }
}

/** One scheduled step with the reason shown for it and the origin of the decision. */
data class PlannedStep(
    val stepId: String,
    val why: String,
    val origin: StepOrigin,
) {
    init {
        require(why.isNotBlank()) { "Scheduled step '$stepId' must carry a non-blank reason" }
    }
}

/**
 * The rule-based [path] expressed as a [PathPlan].
 *
 * The deterministic planner explains steps through the gap analysis rather than carrying its own
 * prose, so [gap] supplies the reason for every scheduled step; [StepOrigin.RULES] then says
 * honestly that no model chose it.
 */
internal fun LearningPath.asPlan(gap: GapResult): PathPlan {
    val reasons = gap.missing.associate { it.stepId to it.reason }
    return PathPlan(
        steps = steps.map { PlannedStep(stepId = it, why = reasons.getValue(it), origin = StepOrigin.RULES) },
        skipped = skipped,
        totalMinutes = totalMinutes,
        estimatedDays = estimatedDays,
        source = source,
    )
}
