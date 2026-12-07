package com.proxify.upskill.skills.catalog

/** What kind of ambition a goal represents. */
enum class GoalType {
    ROLE,
    PROJECT,
    STACK,
}

/**
 * A preset goal: the set of taxonomy skills a [label] describes.
 */
data class GoalPreset(
    val label: String,
    val type: GoalType,
    val targetSkillIds: List<Int>,
)
