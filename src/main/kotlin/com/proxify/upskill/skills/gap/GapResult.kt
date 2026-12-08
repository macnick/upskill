package com.proxify.upskill.skills.gap

/** One required step plus the explanation of why it landed where it did. */
data class GapStep(
    val stepId: String,
    val reason: String,
) {
    init {
        require(reason.isNotBlank()) { "Gap step '$stepId' must carry a non-blank reason" }
    }
}

/**
 * The outcome of comparing a profile against the curriculum.
 *
 * [required] holds every step the goal demands, in catalog order; [known], [skippable] and
 * [missing] partition it, so their sizes add up to `required.size`.
 */
data class GapResult(
    val required: List<GapStep>,
    val known: List<GapStep>,
    val skippable: List<GapStep>,
    val missing: List<GapStep>,
)
