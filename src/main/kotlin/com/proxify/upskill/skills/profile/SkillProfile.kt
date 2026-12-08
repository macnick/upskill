package com.proxify.upskill.skills.profile

import java.time.Instant
import java.util.UUID

/**
 * A saved learner profile: what someone already knows and where they want to go.
 *
 * [skills] is non-empty because a profile with no skills carries no information the gap analysis
 * could use.
 */
data class SkillProfile(
    val id: UUID,
    val createdAt: Instant,
    val goal: LearningGoal,
    val skills: List<SkillAssessment>,
) {
    init {
        require(skills.isNotEmpty()) { "a profile needs at least one assessed skill" }
    }
}
