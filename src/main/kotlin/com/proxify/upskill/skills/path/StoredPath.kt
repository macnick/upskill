package com.proxify.upskill.skills.path

import java.time.Instant
import java.util.UUID

/**
 * A step inside a stored path, as the learner's copy of it.
 *
 * Only what is specific to this learner is stored: [why], which comes from the gap analysis and is
 * the surviving record of why the step is in this path, and [status]. Title, estimates and links
 * stay in the step catalog and are joined on read, so a path cannot drift from the curriculum it
 * was drawn from.
 */
data class ScheduledStep(
    val stepId: String,
    val why: String,
    val status: StepStatus,
) {
    init {
        require(why.isNotBlank()) { "Scheduled step '$stepId' must carry a non-blank reason" }
    }
}

/** A step the learner was cleared of, with the reason, so a path can explain what it left out. */
data class SkippedStep(
    val stepId: String,
    val reason: String,
)

/**
 * A generated learning path as stored for a profile.
 *
 * One path per profile, so `GET /api/profiles/{id}/path` is unambiguous and generating replaces the
 * previous attempt. Preserving progress across a re-plan would need history rows of its own and is
 * a separate decision.
 */
data class StoredPath(
    val profileId: UUID,
    val createdAt: Instant,
    val source: PathSource,
    val totalMinutes: Int,
    val estimatedDays: Int,
    val steps: List<ScheduledStep>,
    val skipped: List<SkippedStep>,
) {
    init {
        require(steps.distinctBy { it.stepId }.size == steps.size) { "Stored path contains duplicate steps" }
        require(skipped.distinctBy { it.stepId }.size == skipped.size) { "Stored path has duplicate skipped steps" }
        require(totalMinutes >= 0) { "totalMinutes must not be negative, was $totalMinutes" }
        require(estimatedDays >= 0) { "estimatedDays must not be negative, was $estimatedDays" }
    }
}
