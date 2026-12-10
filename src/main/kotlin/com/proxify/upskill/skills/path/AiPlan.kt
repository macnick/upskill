package com.proxify.upskill.skills.path

import com.fasterxml.jackson.annotation.JsonAlias

/**
 * What a model is asked to return: an ordered curriculum plus the reasons it left things out.
 *
 * These are *claims about the catalog*, not catalog data. Nothing here is trusted - ids, order and
 * reasons are all checked by [AiPlanValidator] against the real catalog and gap analysis before a
 * plan can become a [LearningPath]. That is also why every field below is nullable rather than
 * defaulted: "the model omitted `est_minutes`" and "the model said 0" are different facts, and an
 * untrusted document must never be able to make construction throw. A blank `reason` on a skip is
 * therefore a validator error with a readable message, not a crash.
 *
 * `@JsonAlias` covers the snake_case spelling a model reaches for when a field is named
 * `est_minutes` in the prompt, which is the most common cosmetic mismatch worth absorbing.
 */
data class AiPlan(
    val steps: List<AiStep>? = null,
    val skipped: List<AiSkip>? = null,
)

/**
 * One step the model wants the learner to do, in the position it wants it done.
 *
 * [estMinutes] is the model's own guess and is deliberately not merged with the catalog estimate:
 * the validator bounds it, and only the planner decides which number a learner is shown. A null
 * [estMinutes] means the model gave no estimate, which is legal - the catalog already has one.
 */
data class AiStep(
    @JsonAlias("step_id")
    val stepId: String? = null,
    val why: String? = null,
    @JsonAlias("est_minutes")
    val estMinutes: Int? = null,
)

/** One step the model chose not to schedule, with the justification the learner is owed. */
data class AiSkip(
    @JsonAlias("step_id")
    val stepId: String? = null,
    val reason: String? = null,
)
