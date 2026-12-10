package com.proxify.upskill.skills.path

/**
 * One reason a parsed [AiPlan] cannot be used, and the only place a plan's defects are named.
 *
 * [kind] exists so a caller can decide *programmatically* what to do next - every
 * [AiPlanErrorKind.ESTIMATE_OUT_OF_RANGE] can be clamped to the catalog's own estimate, whereas a
 * hallucinated id needs a different prompt - and [message] exists so the same defect can be sent
 * back to the model or shown in a log without re-deriving prose from the kind. Authoring the
 * message at the point of detection is what lets it name the specific facts ("`a` needs `b`
 * first") that a kind alone cannot.
 */
data class AiPlanError(
    val kind: AiPlanErrorKind,
    val stepId: String?,
    val message: String,
) {
    init {
        require(message.isNotBlank()) { "An error must explain itself (kind=$kind)" }
    }
}

/** The rules a plan can break. Each value corresponds to exactly one check in [AiPlanValidator]. */
enum class AiPlanErrorKind {
    /** The plan names a step the catalog does not contain: a hallucination. */
    UNKNOWN_STEP,

    /** The plan names the same step twice, so it is unclear whether it is done once or twice. */
    DUPLICATE_STEP,

    /** The step exists but the learner still needs it, so it cannot be skipped. */
    STEP_NOT_REQUIRED,

    /** The plan gives an estimate the curriculum does not allow. */
    ESTIMATE_OUT_OF_RANGE,

    /** The skip names a step the catalog does not contain. */
    UNKNOWN_SKIPPED_STEP,

    /** The skip names a step that exists but that the gap analysis did not clear. */
    SKIP_NOT_CLEARED,

    /** The skip has no justification, which leaves the learner unable to tell skip from omission. */
    BLANK_SKIP_REASON,

    /** The same step appears twice in the skip list. */
    DUPLICATE_SKIPPED_STEP,

    /** The same step is both scheduled and skipped, which cannot both be true. */
    CONTRADICTORY_STEP,

    /** A step is scheduled before a step it depends on. */
    PREREQUISITE_OUT_OF_ORDER,

    /** The plan is empty although the learner has steps to do. */
    EMPTY_PLAN,
}
