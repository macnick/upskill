package com.proxify.upskill.skills.path

/**
 * Outcome of checking a parsed [AiPlan] against the curriculum and the gap analysis.
 *
 * Two outcomes, both carrying something useful. [Invalid] lists every defect found rather than the
 * first, because a re-prompt that reports one mistake per round trip costs a model call per
 * mistake. [Valid] is not merely a pass: it also reports [Valid.omittedStepIds], the steps the
 * learner needed and the plan left out.
 *
 * Omissions are not errors by design. A model that drops two 240-minute steps to keep a path
 * realistic has made a judgement call, not a formatting mistake, and the caller - not the
 * validator - decides whether a shorter plan is acceptable or the deterministic planner is fairer.
 */
sealed interface AiPlanValidationResult {
    /**
     * The plan breaks no rule. [plan] is safe to turn into a path; [omittedStepIds] is in gap
     * order and is empty whenever the plan covers everything the learner still needs.
     */
    data class Valid(
        val plan: AiPlan,
        val omittedStepIds: List<String> = emptyList(),
    ) : AiPlanValidationResult

    /** The plan cannot be used as it stands. [errors] is never empty. */
    data class Invalid(
        val errors: List<AiPlanError>,
    ) : AiPlanValidationResult {
        init {
            require(errors.isNotEmpty()) { "An invalid result must carry at least one error" }
        }

        /** The messages, in detection order, ready to paste into a re-prompt. */
        val messages: List<String>
            get() = errors.map(AiPlanError::message)
    }
}
