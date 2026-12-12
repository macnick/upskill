package com.proxify.upskill.skills.path.api

/**
 * Body of `POST /api/profiles/{id}/path/reorder-proposal`.
 *
 * [verdict] is the answer to the question that was asked and [applied] whether the stored path
 * changed; they are separate because "no" and "nothing moved" are different facts, and "yes, and it
 * moved" should not have to be inferred. [explanation] is the sentence for the learner, written by the
 * model where one answered and by the rules where they did not.
 *
 * [notice] is null unless something about *how* the verdict was arrived at cannot be inferred from the
 * verdict itself: that the rules decided without consulting a model, or that a model was asked and
 * unavailable so the move went ahead on the rules' authority alone.
 */
data class ReorderProposalResponse(
    val stepId: String,
    val requestedPosition: Int,
    val verdict: String,
    val explanation: String,
    val applied: Boolean,
    val notice: String? = null,
)
