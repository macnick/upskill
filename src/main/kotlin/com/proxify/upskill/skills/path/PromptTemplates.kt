package com.proxify.upskill.skills.path

import com.proxify.upskill.skills.catalog.SkillTaxonomy
import com.proxify.upskill.skills.catalog.StepCatalog
import com.proxify.upskill.skills.gap.GapResult
import com.proxify.upskill.skills.gap.GapStep
import com.proxify.upskill.skills.profile.SkillAssessment
import com.proxify.upskill.skills.profile.SkillProfile

/**
 * The exact text sent to the model, built from real data.
 *
 * Two decisions shape it. First, the model is shown only what it is allowed to use: the candidate
 * steps are the *missing* ones, so an id outside the list is by construction a mistake rather than
 * a judgement call - which is what [AiPlanValidator]'s `UNKNOWN_STEP` rule assumes. Second, skill
 * *ids* are joined with their taxonomy *names* before anything is sent: `75` tells a model nothing,
 * "Java (id 75)" is the difference between a plausible plan and a guess.
 *
 * The JSON schema is repeated verbatim in the system message because `response_format=json_object`
 * guarantees only that the reply parses as JSON, not which keys it uses.
 */
internal object PromptTemplates {
    /** Role, hard rules and the exact output shape. Sent unchanged on every call. */
    val SYSTEM: String =
        """
        You are an experienced technical coach. You turn a developer profile into one ordered
        learning path, chosen only from the candidate steps you are given.

        Rules:
        - Schedule every step from the CANDIDATE STEPS list. You may ONLY use ids from that list;
          never invent, rename or reuse an id from anywhere else.
        - A step must appear after every prerequisite of it that your own plan schedules.
        - "why" is one short sentence addressed to the learner, saying why this step is next for
          them. Do not repeat the title verbatim.
        - "estMinutes" is optional. If you give it, it must be a whole number between 5 and 240.
        - The "skipped" list may only contain ids from the ALREADY COVERED list, and every entry
          needs a non-blank reason that tells the learner what lets them skip.
        - Reply with a single JSON object and nothing else, exactly in this shape:

        {"steps":[{"stepId":"string","why":"string","estMinutes":0}],"skipped":[{"stepId":"string","reason":"string"}]}
        """.trimIndent()

    /**
     * The learner's situation and the closed set of step ids, in [FallbackPathPlanner]'s own terms:
     * names not numbers where names exist, reasons for the cleared steps so a skip can quote them.
     */
    fun userMessage(
        profile: SkillProfile,
        taxonomy: SkillTaxonomy,
        gap: GapResult,
        catalog: StepCatalog,
    ): String =
        buildString {
            appendLine("## LEARNER PROFILE")
            profile.skills.forEach { appendLine(assessmentLine(it, taxonomy)) }
            appendLine()
            appendLine("## GOAL")
            appendLine(goalLine(profile, taxonomy))
            appendLine()
            appendLine("## CANDIDATE STEPS (the only ids you may schedule)")
            appendSteps(catalog, gap.missing)
            appendLine()
            appendLine("## ALREADY COVERED (the only ids you may put in \"skipped\")")
            appendCovered(gap, catalog)
            append("Schedule every candidate step, in an order that respects prerequisites.")
        }

    /**
     * The second and final call's user message: the original ask plus everything wrong with the
     * first answer, in the wording the spec prescribes.
     *
     * The whole problem list travels, not the first failure, because the validator already reports
     * every defect at once and a model fixing one defect per round trip would need a call per
     * defect - and the call budget is two.
     */
    fun correction(
        originalUserMessage: String,
        problems: List<String>,
    ): String =
        buildString {
            append(originalUserMessage)
            appendLine()
            appendLine()
            appendLine("Your previous answer had these problems:")
            problems.forEach { appendLine("- $it") }
            appendLine("Fix them. Reply with the full corrected JSON object only.")
        }

    private fun assessmentLine(
        assessment: SkillAssessment,
        taxonomy: SkillTaxonomy,
    ): String {
        val name = taxonomy.byId(assessment.skillId)?.name ?: "Unknown skill"
        return "- $name (id ${assessment.skillId}): level ${assessment.level}/5, ${assessment.years} years"
    }

    private fun goalLine(
        profile: SkillProfile,
        taxonomy: SkillTaxonomy,
    ): String {
        val goal = profile.goal
        return "- ${goal.type} \"${goal.label}\", targets ${goal.targetSkillIds.joinToString { it.name(taxonomy) }}," +
            " ${goal.minutesPerDay} minutes a day"
    }

    private fun Int.name(taxonomy: SkillTaxonomy): String = "${taxonomy.byId(this)?.name ?: "?"} (id $this)"

    /** Catalog entries for candidate steps: the validator's inputs, so the model sees them too. */
    private fun StringBuilder.appendSteps(
        catalog: StepCatalog,
        gapSteps: List<GapStep>,
    ) {
        gapSteps.forEach { gapStep ->
            val step = catalog.byId(gapStep.stepId) ?: return@forEach
            val prerequisites = step.prerequisites.joinToString(", ").ifEmpty { "none" }
            appendLine(
                "- ${step.id} | ${step.title} | prerequisites: $prerequisites " +
                    "| estMinutes: ${step.estMinutes} | why you need it: ${gapStep.reason}",
            )
        }
    }

    /**
     * The steps a skip may name, with the reason the gap analysis gave - so a skip can quote
     * something true instead of inventing a justification the validator would still have to trust.
     */
    private fun StringBuilder.appendCovered(
        gap: GapResult,
        catalog: StepCatalog,
    ) {
        val covered = (gap.known + gap.skippable).distinctBy(GapStep::stepId)
        if (covered.isEmpty()) {
            appendLine("- (none: nothing can be skipped)")
            return
        }
        covered.forEach {
            appendLine("- ${it.stepId} | ${catalog.byId(it.stepId)?.title ?: "unknown step"} | ${it.reason}")
        }
    }
}
