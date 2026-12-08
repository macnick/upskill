package com.proxify.upskill.skills.gap

import com.proxify.upskill.skills.catalog.SkillTaxonomy
import com.proxify.upskill.skills.profile.SkillAssessment

/**
 * The skills a learner has demonstrated, plus the reasoning needed to explain coverage.
 *
 * An assessment counts from [MIN_MASTERED_LEVEL] upwards, and via
 * [SkillTaxonomy.covered] it also counts as every broader skill: rating Spring Boot 4 implies
 * Java, never the other way round.
 *
 * When several assessments cover a skill the highest rating wins, so reasons quote the strongest
 * claim the learner made.
 */
internal class MasteredSkills(
    private val taxonomy: SkillTaxonomy,
    private val assessments: Collection<SkillAssessment>,
) {
    private val qualifying: List<SkillAssessment> =
        assessments
            .filter { it.level >= MIN_MASTERED_LEVEL }
            .sortedWith(compareByDescending<SkillAssessment> { it.level }.thenBy { it.skillId })

    private val coveredBySkillId: Map<Int, Set<Int>> =
        qualifying.associate { it.skillId to taxonomy.covered(listOf(it.skillId)) }

    /** Every skill id implied by the qualifying assessments, including ancestors. */
    val ids: Set<Int> = coveredBySkillId.values.flatten().toSet()

    /** The assessment that covers [skillId] most strongly, or null if nothing does. */
    fun implying(skillId: Int): SkillAssessment? = qualifying.find { skillId in coveredBySkillId.getValue(it.skillId) }

    /** The learner's rating of [skillId] even if it falls below the mastered threshold. */
    fun anyRating(skillId: Int): SkillAssessment? = assessments.firstOrNull { it.skillId == skillId }

    fun name(skillId: Int): String = taxonomy.byId(skillId)?.name ?: "skill $skillId"

    /** Human-readable form of the strongest assessment that covers [skillId], e.g. `Python 4/5`. */
    fun describe(skillId: Int): String {
        val assessment = requireNotNull(implying(skillId)) { "no assessment covers skill $skillId" }
        val label = name(assessment.skillId)
        val implied = if (assessment.skillId == skillId) "" else " (implies ${name(skillId)})"
        return "$label$implied ${assessment.level}/5"
    }

    companion object {
        const val MIN_MASTERED_LEVEL = 3
    }
}
