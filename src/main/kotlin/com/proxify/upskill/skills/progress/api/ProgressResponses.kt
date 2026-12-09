package com.proxify.upskill.skills.progress.api

/**
 * How far through a learning path a profile is.
 *
 * [percent] is rounded down, so it only reaches 100 when nothing is left; [complete] is the flag to
 * branch on. [nextStep] is a step id - the client already has titles from `GET /api/profiles/{id}/path`
 * - and is null when there is nothing to suggest: finished when [complete] is true, or waiting on
 * another step (see [blockedSteps]) when it is false.
 */
data class ProgressResponse(
    val doneCount: Int,
    val totalCount: Int,
    val percent: Int,
    val minutesDone: Int,
    val minutesRemaining: Int,
    val nextStep: String?,
    val blockedSteps: List<BlockedStepResponse>,
    val complete: Boolean,
)

/** A TODO step that cannot be started yet and the steps of the path that are holding it back. */
data class BlockedStepResponse(
    val stepId: String,
    val blockedBy: List<String>,
)
