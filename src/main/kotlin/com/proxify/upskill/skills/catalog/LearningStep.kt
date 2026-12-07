package com.proxify.upskill.skills.catalog

/** How far into the stack a step sits. */
enum class StepLevel {
    BEGINNER,
    INTERMEDIATE,
    ADVANCED,
}

/** One resource reference; official documentation preferred. */
data class StepResource(
    val title: String,
    val url: String,
)

/**
 * A single learnable unit of the curriculum.
 *
 * [prerequisites] are step ids to complete first. [equivalentSkillIds] are taxonomy ids whose
 * mastery already covers this step, which is what makes a step skippable for someone arriving
 * from another language.
 */
data class LearningStep(
    val id: String,
    val title: String,
    val targetSkillId: Int,
    val level: StepLevel,
    val estMinutes: Int,
    val prerequisites: List<String> = emptyList(),
    val resources: List<StepResource> = emptyList(),
    val equivalentSkillIds: List<Int> = emptyList(),
)
