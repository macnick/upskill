package com.proxify.upskill.skills.profile.api

import java.time.Instant

/** A taxonomy skill as offered to the UI picker. */
data class SkillLookupResponse(
    val id: Int,
    val name: String,
    val parentId: Int?,
)

/** A goal preset as offered to the UI. */
data class GoalOptionResponse(
    val label: String,
    val type: String,
    val targetSkillIds: List<Int>,
)

/** A stored profile with taxonomy names resolved. */
data class ProfileResponse(
    val id: String,
    val createdAt: java.time.Instant,
    val goalType: String,
    val goalLabel: String,
    val targetSkills: List<ProfileSkillReference>,
    val minutesPerDay: Int,
    val skills: List<SkillAssessmentResponse>,
)

/**
 * One profile in the `GET /api/profiles` list: enough to choose it, and nothing that costs a lookup.
 *
 * The assessments are omitted on purpose - a picker sorts by goal, and the skills of whichever profile
 * is chosen come back from `GET /api/profiles/{id}`.
 */
data class ProfileSummaryResponse(
    val id: String,
    val createdAt: Instant,
    val goalLabel: String,
    val goalType: String,
    val minutesPerDay: Int,
    val skillCount: Int,
)

/** A skill id paired with the name resolved from the taxonomy. */
data class ProfileSkillReference(
    val skillId: Int,
    val name: String,
)

/** One assessed skill in a profile response. */
data class SkillAssessmentResponse(
    val skillId: Int,
    val name: String,
    val level: Int,
    val years: Double,
)
