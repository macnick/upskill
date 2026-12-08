package com.proxify.upskill.skills.profile

import com.proxify.upskill.skills.catalog.GoalType

/**
 * What the learner wants to reach, with the pace they can commit to.
 *
 * [targetSkillIds] are taxonomy ids. [minutesPerDay] bounds how the later path planner spreads
 * steps over days.
 */
data class LearningGoal(
    val type: GoalType,
    val label: String,
    val targetSkillIds: List<Int>,
    val minutesPerDay: Int,
) {
    init {
        require(label.isNotBlank()) { "goal label must not be blank" }
        require(targetSkillIds.isNotEmpty()) { "goal must target at least one skill" }
        require(minutesPerDay in MIN_MINUTES_PER_DAY..MAX_MINUTES_PER_DAY) {
            "minutesPerDay must be in $MIN_MINUTES_PER_DAY..$MAX_MINUTES_PER_DAY, was $minutesPerDay"
        }
    }

    companion object {
        const val MIN_MINUTES_PER_DAY = 5
        const val MAX_MINUTES_PER_DAY = 480
    }
}
