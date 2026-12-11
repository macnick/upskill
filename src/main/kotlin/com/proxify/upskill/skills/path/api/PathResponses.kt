package com.proxify.upskill.skills.path.api

import java.time.Instant

/**
 * A learning path: the steps in order, with totals, and what was cleared.
 *
 * [source] tells the client whether a model or the deterministic planner produced this path, so the
 * UI can be honest about it. [totalMinutes] covers every scheduled step, done ones included.
 *
 * [estimatedDays] is the estimate the path was last planned at, and [minutesPerDay] is the pace
 * behind it - echoed because a re-plan can change the pace without changing the profile. A re-plan
 * counts only the steps still to do, so the figure means "days of work left"; marking a step done
 * does not by itself recompute it, so a path with progress and no re-plan yet still shows the day
 * count its full schedule needed. [replanNote] explains what the last re-plan changed and is null
 * when the path has never been re-planned.
 *
 * [notice] is separate because it belongs to the moment the path was *generated*: it says why a model
 * was not used, or why a model-planned path is not exactly what the model returned. Re-planning never
 * rewrites it, so a reader can tell the two kinds of "something changed" apart. Both are null when
 * there is nothing to disclose.
 */
data class PathResponse(
    val profileId: String,
    val createdAt: Instant,
    val source: String,
    val totalMinutes: Int,
    val estimatedDays: Int,
    val minutesPerDay: Int,
    val replanNote: String?,
    val notice: String?,
    val steps: List<PathStepResponse>,
    val skipped: List<SkippedResponse>,
)

/**
 * One scheduled step with its catalog content resolved and its progress status.
 *
 * [origin] says who decided this step belongs in the path: `AI` (a model chose it), `ADDED` (a model
 * left it out and it was scheduled back in) or `RULES` (the deterministic planner put it there).
 * [estMinutes] is always the catalog's, never a model's, so one step never costs two amounts
 * depending on who was asked.
 */
data class PathStepResponse(
    val stepId: String,
    val title: String,
    val why: String,
    val estMinutes: Int,
    val prerequisites: List<String>,
    val resources: List<ResourceResponse>,
    val status: String,
    val origin: String,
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
