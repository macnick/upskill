package com.proxify.upskill.skills.gap

import com.proxify.upskill.skills.catalog.LearningStep

/**
 * Turns a coverage decision into the sentence the UI shows.
 *
 * Every reason names at least one taxonomy skill, because "already covered" is only convincing
 * when it says which skill covered it.
 */
internal class GapReasons(
    private val mastered: MasteredSkills,
    private val goalTargetIds: Set<Int>,
) {
    /**
     * Why the step is on the path at all, independent of whether the learner still needs it.
     *
     * Phrased from the goal rather than the learner's skills, so a step can appear here and in
     * [known] without the two reasons contradicting each other.
     */
    fun required(step: LearningStep): String {
        val target = mastered.name(step.targetSkillId)
        return if (step.targetSkillId in goalTargetIds) {
            "Your goal targets $target, which this step teaches."
        } else {
            "Your goal covers $target, a narrower skill this step teaches."
        }
    }

    /** The step's own subject is among the skills the learner already has. */
    fun known(step: LearningStep): String {
        val coverage = mastered.describe(step.targetSkillId)
        return "You rate $coverage, which covers ${step.title.lowercase()}."
    }

    /**
     * An [LearningStep.equivalentSkillIds] entry is covered, so the step is skippable even though
     * its own subject is not. The reason quotes the skill that actually matched rather than every
     * equivalent the step lists, so the learner can see which rule fired.
     */
    fun skippable(
        step: LearningStep,
        equivalentSkillId: Int,
    ): String =
        "You rate ${mastered.describe(equivalentSkillId)}, which this catalog treats as equivalent " +
            "coverage for ${mastered.name(step.targetSkillId)}."

    /** Nothing the learner reported covers the step. */
    fun missing(step: LearningStep): String {
        val target = mastered.name(step.targetSkillId)
        val rated = mastered.anyRating(step.targetSkillId)
        if (rated != null) {
            return "You rate $target ${rated.level}/5, below level ${MasteredSkills.MIN_MASTERED_LEVEL}, " +
                "so ${step.title.lowercase()} is still on your path."
        }
        val equivalents = step.equivalentSkillIds.map(mastered::name)
        val suffix = if (equivalents.isEmpty()) "" else ", and none of ${equivalents.joinToString()}"
        return "You have no $target skill at level ${MasteredSkills.MIN_MASTERED_LEVEL} or above$suffix."
    }
}
