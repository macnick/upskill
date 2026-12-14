package com.proxify.upskill.skills.path

import com.proxify.upskill.skills.profile.LearningGoal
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
    val origin: StepOrigin = StepOrigin.RULES,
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
 * previous attempt.
 *
 * [minutesPerDay] is the pace [estimatedDays] was computed at, stored rather than re-read from the
 * profile because re-planning can change the pace without changing the profile (Decision D13).
 * [replanNote] records what the last re-plan changed and is null for a path that has never been
 * re-planned.
 *
 * [notice] is the planner's own disclosure - why a model was not used, or why the model's plan is
 * not quite what is on screen - and is null when the path is exactly what the model returned. Like
 * [replanNote] it is a sentence meant for a learner, and unlike it, it belongs to the generation
 * rather than to any later re-plan, so re-planning leaves it alone.
 *
 * [version] is the concurrency token of the row this path was read from, not a fact about the plan:
 * it is what lets [com.proxify.upskill.skills.path.persistence.PathRepository.update] refuse to
 * overwrite a change made by a request that raced this one. Callers building a path that has never
 * been stored leave it at 0; anything read back through the repository carries the real value.
 */
data class StoredPath(
    val profileId: UUID,
    val createdAt: Instant,
    val source: PathSource,
    val totalMinutes: Int,
    val estimatedDays: Int,
    val minutesPerDay: Int,
    val replanNote: String?,
    val notice: String? = null,
    val steps: List<ScheduledStep>,
    val skipped: List<SkippedStep>,
    val version: Long = 0,
) {
    init {
        require(steps.distinctBy { it.stepId }.size == steps.size) { "Stored path contains duplicate steps" }
        require(skipped.distinctBy { it.stepId }.size == skipped.size) { "Stored path has duplicate skipped steps" }
        require(totalMinutes >= 0) { "totalMinutes must not be negative, was $totalMinutes" }
        require(estimatedDays >= 0) { "estimatedDays must not be negative, was $estimatedDays" }
        require(minutesPerDay in LearningGoal.MIN_MINUTES_PER_DAY..LearningGoal.MAX_MINUTES_PER_DAY) {
            "minutesPerDay must be in ${LearningGoal.MIN_MINUTES_PER_DAY}..${LearningGoal.MAX_MINUTES_PER_DAY}, " +
                "was $minutesPerDay"
        }
        require(replanNote == null || replanNote.isNotBlank()) { "replanNote must be null or non-blank" }
        require(notice == null || notice.isNotBlank()) { "notice must be null or non-blank" }
    }
}
