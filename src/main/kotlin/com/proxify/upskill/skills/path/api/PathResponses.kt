package com.proxify.upskill.skills.path.api

import java.time.Instant

/**
 * A generated learning path: the steps in order, with totals, and what was cleared.
 *
 * [source] tells the client whether a model or the deterministic planner produced this path, so the
 * UI can be honest about it.
 */
data class PathResponse(
    val profileId: String,
    val createdAt: Instant,
    val source: String,
    val totalMinutes: Int,
    val estimatedDays: Int,
    val steps: List<PathStepResponse>,
    val skipped: List<SkippedResponse>,
)

/** One scheduled step with its catalog content resolved and its progress status. */
data class PathStepResponse(
    val stepId: String,
    val title: String,
    val why: String,
    val estMinutes: Int,
    val prerequisites: List<String>,
    val resources: List<ResourceResponse>,
    val status: String,
)

/** A reading link for a step. */
data class ResourceResponse(
    val title: String,
    val url: String,
)

/** A step the learner does not have to do, with the reason it was cleared. */
data class SkippedResponse(
    val stepId: String,
    val title: String,
    val reason: String,
)
