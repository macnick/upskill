package com.proxify.upskill.skills.path

import com.proxify.upskill.skills.catalog.GoalType
import com.proxify.upskill.skills.catalog.SkillTaxonomyLoader
import com.proxify.upskill.skills.catalog.StepCatalog
import com.proxify.upskill.skills.catalog.StepCatalogLoader
import com.proxify.upskill.skills.gap.GapResult
import com.proxify.upskill.skills.gap.GapStep
import com.proxify.upskill.skills.profile.LearningGoal
import com.proxify.upskill.skills.profile.SkillAssessment
import com.proxify.upskill.skills.profile.SkillProfile
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import tools.jackson.databind.json.JsonMapper
import java.time.Instant
import java.util.UUID

/**
 * Parser and validator joined up, against the catalog the product actually ships.
 *
 * [AiPlanValidatorTest] uses a four-step synthetic curriculum because that is the right place to
 * prove one rule at a time; it cannot show that a plan written with real step ids survives the round
 * trip, nor that the two planners agree. The check that matters is the second one: a plan the model
 * produces has to clear a bar the deterministic planner already passes, so "the AI plan was
 * rejected" never means "the validator is stricter than our own planner".
 */
class AiPlanAgainstRealCatalogTest {
    private val mapper = JsonMapper.builder().build()
    private val parser = AiPlanParser(mapper)
    private val validator = AiPlanValidator()

    private val catalog: StepCatalog = StepCatalogLoader(mapper, SkillTaxonomyLoader(mapper)).load()

    /** Every step of the shipped curriculum is still needed, so nothing is excused from the checks. */
    private val gap: GapResult =
        GapResult(
            required = catalog.steps.map { GapStep(it.id, "Your goal targets Kotlin.") },
            known = emptyList(),
            skippable = emptyList(),
            missing = catalog.steps.map { GapStep(it.id, "Your goal targets Kotlin.") },
        )

    /** Order the deterministic planner itself produces, which the AI validator must also accept. */
    private val plannedOrder: List<String> = FallbackPathPlanner().plan(gap, profile(), catalog).steps

    private fun profile(): SkillProfile =
        SkillProfile(
            id = UUID.randomUUID(),
            createdAt = Instant.parse("2025-01-01T00:00:00Z"),
            goal = LearningGoal(GoalType.STACK, "Kotlin backend", listOf(124), 45),
            skills = listOf(SkillAssessment(skillId = 124, level = 1, years = 0.0)),
        )

    private fun planOf(order: List<String>): AiPlan = AiPlan(steps = order.map { AiStep(stepId = it) })

    private companion object {
        /** Fence markers, held as constants because a raw literal of three backticks reads as noise. */
        val FENCE_OPEN = "`".repeat(3) + "json"
        val FENCE_CLOSE = "`".repeat(3)
    }

    @Test
    fun `the deterministic planner's own order satisfies the AI validator`() {
        val result = validator.validate(planOf(plannedOrder), gap, catalog)

        assertThat(result).isInstanceOf(AiPlanValidationResult.Valid::class.java)
        assertThat((result as AiPlanValidationResult.Valid).omittedStepIds).isEmpty()
    }

    @Test
    fun `a fenced plan built from real step ids parses and validates`() {
        val body =
            plannedOrder
                .mapNotNull(catalog::byId)
                .joinToString(",") { step ->
                    """{"stepId": "${step.id}", "why": "Builds your foundations.", "estMinutes": ${step.estMinutes}}"""
                }

        val parsed = parser.parse(FENCE_OPEN + "\n{\"steps\": [$body]}\n" + FENCE_CLOSE)

        assertThat(parsed).isInstanceOf(AiPlanParseResult.Valid::class.java)
        val steps = requireNotNull((parsed as AiPlanParseResult.Valid).plan.steps)
        assertThat(steps).hasSize(catalog.size)
        assertThat(steps.mapNotNull(AiStep::estMinutes)).hasSize(catalog.size)
        assertThat(validator.validate(AiPlan(steps = steps, skipped = emptyList()), gap, catalog))
            .isInstanceOf(AiPlanValidationResult.Valid::class.java)
    }

    @Test
    fun `a reversed curriculum is rejected only for its ordering`() {
        val result = validator.validate(planOf(plannedOrder.reversed()), gap, catalog)

        assertThat(result).isInstanceOf(AiPlanValidationResult.Invalid::class.java)
        val errors = (result as AiPlanValidationResult.Invalid).errors
        assertThat(errors.map(AiPlanError::kind).distinct())
            .containsExactly(AiPlanErrorKind.PREREQUISITE_OUT_OF_ORDER)
        assertThat(errors).allSatisfy { error ->
            assertThat(error.message).isNotBlank()
        }
    }

    /** The catalog entry for [id], as a step carrying that entry's own estimate. */
    private fun estimateOf(id: String): AiStep? {
        val step = catalog.byId(id) ?: return null
        return AiStep(stepId = id, estMinutes = step.estMinutes)
    }

    @Test
    fun `the catalog's own estimates are inside the bound the validator enforces`() {
        // The two bounds come from StepCatalog, so this fails loudly if a catalog edit ever makes a
        // step's own estimate something a model quoting it back would be rejected for.
        val steps = plannedOrder.mapNotNull(::estimateOf)
        val plan = AiPlan(steps = steps)

        assertThat(steps).hasSize(catalog.size)
        assertThat(validator.validate(plan, gap, catalog)).isInstanceOf(AiPlanValidationResult.Valid::class.java)
    }
}
