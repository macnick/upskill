package com.proxify.upskill.skills.path

import com.proxify.upskill.skills.gap.GapStep

/** Where a learning path came from. */
enum class PathSource {
    /** Produced by [AiPathPlanner] from a model's plan that passed every validation rule. */
    AI,

    /** Produced by [FallbackPathPlanner] from the gap analysis alone, without a model. */
    FALLBACK,
}

/**
 * The ordered curriculum a learner should work through next.
 *
 * [steps] are step ids in the order they should be done; the step content itself stays in the
 * catalog. [skipped] carries the steps the learner does not need, with the reason the gap analysis
 * gave, so a UI can show "you can skip this because ..." instead of silently dropping work.
 *
 * [estimatedDays] is the wall-clock length at the learner's stated pace: [totalMinutes] spread over
 * whole days, rounded up so a part-day still counts as a day.
 */
data class LearningPath(
    val steps: List<String>,
    val totalMinutes: Int,
    val estimatedDays: Int,
    val source: PathSource,
    val skipped: List<GapStep>,
) {
    init {
        require(steps.distinct().size == steps.size) { "Learning path contains duplicate steps" }
        require(totalMinutes >= 0) { "totalMinutes must not be negative, was $totalMinutes" }
        require(estimatedDays >= 0) { "estimatedDays must not be negative, was $estimatedDays" }
    }
}
