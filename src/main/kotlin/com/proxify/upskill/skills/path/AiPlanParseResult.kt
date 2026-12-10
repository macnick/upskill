package com.proxify.upskill.skills.path

/**
 * Outcome of reading model text as an [AiPlan].
 *
 * A caller that receives a failure can build a re-prompt straight from [Invalid.errors] without
 * touching an exception, which is what lets the planner fall back to
 * [FallbackPathPlanner][com.proxify.upskill.skills.path.FallbackPathPlanner] in one branch.
 */
sealed interface AiPlanParseResult {
    /** Structurally sound JSON of the expected shape. Not yet *valid* - see [AiPlanValidator]. */
    data class Valid(
        val plan: AiPlan,
    ) : AiPlanParseResult

    /** The text could not be read as a plan. [errors] is never empty and never blank. */
    data class Invalid(
        val errors: List<String>,
    ) : AiPlanParseResult {
        init {
            require(errors.isNotEmpty()) { "An invalid parse result must explain itself" }
            require(errors.none(String::isBlank)) { "Parse error messages must not be blank" }
        }

        constructor(error: String) : this(listOf(error))
    }
}
