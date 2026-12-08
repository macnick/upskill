package com.proxify.upskill.skills.gap

import com.proxify.upskill.skills.catalog.SkillTaxonomy
import com.proxify.upskill.skills.catalog.StepCatalog
import com.proxify.upskill.skills.profile.SkillProfile
import org.springframework.stereotype.Service

/**
 * Decides which curriculum steps a profile still needs.
 *
 * The class holds no mutable state and reads nothing but its two collaborators and the profile it
 * is given, so every function is pure and directly unit-testable without storage or a clock.
 */
@Service
class GapAnalysisService(
    private val taxonomy: SkillTaxonomy,
    private val catalog: StepCatalog,
) {
    /**
     * What the goal asks for: the goal's own target skills plus everything narrower than them, so
     * aiming at Spring Boot also asks for steps that teach a Spring Boot sub-skill.
     */
    fun goalSkillIds(profile: SkillProfile): Set<Int> =
        profile.goal.targetSkillIds
            .flatMap { target -> listOf(target) + taxonomy.descendantsOf(target) }
            .toSet()

    /** Skills the learner can demonstrate, widened to the broader skills they imply. */
    fun masteredIds(profile: SkillProfile): Set<Int> = MasteredSkills(taxonomy, profile.skills).ids

    /** Partitions the required steps into known, skippable and missing, each with a reason. */
    fun analyse(profile: SkillProfile): GapResult {
        val mastered = MasteredSkills(taxonomy, profile.skills)
        val goalSkills = goalSkillIds(profile)
        val reasons = GapReasons(mastered, profile.goal.targetSkillIds.toSet())
        val required = catalog.steps.filter { it.targetSkillId in goalSkills }

        val known = mutableListOf<GapStep>()
        val skippable = mutableListOf<GapStep>()
        val missing = mutableListOf<GapStep>()
        required.forEach { step ->
            val equivalent = step.equivalentSkillIds.firstOrNull { it in mastered.ids }
            when {
                step.targetSkillId in mastered.ids -> known.add(GapStep(step.id, reasons.known(step)))
                equivalent != null -> skippable.add(GapStep(step.id, reasons.skippable(step, equivalent)))
                else -> missing.add(GapStep(step.id, reasons.missing(step)))
            }
        }

        return GapResult(
            required = required.map { GapStep(it.id, reasons.required(it)) },
            known = known,
            skippable = skippable,
            missing = missing,
        )
    }
}
