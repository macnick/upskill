package com.proxify.upskill.skills.profile

/**
 * A learner's stated proficiency in one taxonomy skill.
 *
 * [skillId] has to name a node of the skill taxonomy. That cross-reference cannot be checked
 * here, so [ProfileService] rejects unknown ids before anything is stored.
 */
data class SkillAssessment(
    val skillId: Int,
    val level: Int,
    val years: Double,
) {
    init {
        require(level in MIN_LEVEL..MAX_LEVEL) { "level must be in $MIN_LEVEL..$MAX_LEVEL, was $level" }
        require(years >= MIN_YEARS) { "years must be at least $MIN_YEARS, was $years" }
    }

    companion object {
        const val MIN_LEVEL = 1
        const val MAX_LEVEL = 5
        const val MIN_YEARS = 0.0
    }
}
