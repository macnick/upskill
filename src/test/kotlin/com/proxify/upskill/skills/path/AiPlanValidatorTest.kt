package com.proxify.upskill.skills.path

import com.proxify.upskill.skills.catalog.LearningStep
import com.proxify.upskill.skills.catalog.Skill
import com.proxify.upskill.skills.catalog.SkillTaxonomy
import com.proxify.upskill.skills.catalog.StepCatalog
import com.proxify.upskill.skills.catalog.StepLevel
import com.proxify.upskill.skills.gap.GapResult
import com.proxify.upskill.skills.gap.GapStep
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

/**
 * Each rule gets its own case, so a rule that stops firing fails one test with its own name rather
 * than a combined "bad plan" test.
 *
 * The curriculum is four steps in a chain, `a -> b -> c` plus `d` which needs nothing, which is
 * enough to state an ordering violation in one line. `d` is deliberately outside the learner's
 * `missing` set so "scheduled something not required" has a real example.
 */
class AiPlanValidatorTest {
    private val taxonomy = SkillTaxonomy.of(listOf(Skill(id = 124, name = "Kotlin", parentId = null)))

    private val catalog =
        StepCatalog.of(
            steps =
                listOf(
                    step(id = "a", prerequisites = emptyList()),
                    step(id = "b", prerequisites = listOf("a")),
                    step(id = "c", prerequisites = listOf("b")),
                    step(id = "d", prerequisites = emptyList()),
                ),
            taxonomy = taxonomy,
        )

    /** The learner needs a, b and c; they are cleared of d and hold nothing else. */
    private val gap =
        GapResult(
            required = listOf(gapStep("a"), gapStep("b"), gapStep("c"), gapStep("d")),
            known = listOf(gapStep("d", "You already know this.")),
            skippable = emptyList(),
            missing = listOf(gapStep("a"), gapStep("b"), gapStep("c")),
        )

    private val validator = AiPlanValidator()

    private fun step(
        id: String,
        prerequisites: List<String>,
    ): LearningStep =
        LearningStep(
            id = id,
            title = "Title of $id",
            targetSkillId = 124,
            level = StepLevel.BEGINNER,
            estMinutes = 30,
            prerequisites = prerequisites,
        )

    private fun gapStep(
        id: String,
        reason: String = "Your goal targets Kotlin.",
    ): GapStep = GapStep(stepId = id, reason = reason)

    private fun plan(
        steps: List<AiStep>,
        skipped: List<AiSkip> = emptyList(),
    ): AiPlan = AiPlan(steps = steps, skipped = skipped)

    private fun errorsOf(result: AiPlanValidationResult): List<AiPlanError> {
        assertThat(result).isInstanceOf(AiPlanValidationResult.Invalid::class.java)
        return (result as AiPlanValidationResult.Invalid).errors
    }

    private fun kindsOf(result: AiPlanValidationResult): List<AiPlanErrorKind> = errorsOf(result).map(AiPlanError::kind)

    private fun errorFor(
        result: AiPlanValidationResult,
        kind: AiPlanErrorKind,
    ): AiPlanError = errorsOf(result).single { it.kind == kind }

    @Test
    fun `a plan that schedules the missing steps in order is valid and omits nothing`() {
        val result = validator.validate(plan(listOf(AiStep("a"), AiStep("b"), AiStep("c"))), gap, catalog)

        assertThat(result).isInstanceOf(AiPlanValidationResult.Valid::class.java)
        assertThat((result as AiPlanValidationResult.Valid).omittedStepIds).isEmpty()
    }

    @Test
    fun `a skip of a known step with a reason is valid`() {
        val result =
            validator.validate(
                plan(
                    steps = listOf(AiStep("a"), AiStep("b"), AiStep("c")),
                    skipped = listOf(AiSkip(stepId = "d", reason = "You rate Kotlin 4/5.")),
                ),
                gap,
                catalog,
            )

        assertThat(result).isInstanceOf(AiPlanValidationResult.Valid::class.java)
    }

    @Test
    fun `a step the catalog does not contain is reported by name`() {
        val result = validator.validate(plan(listOf(AiStep("kotlin-telepathy"))), gap, catalog)

        assertThat(kindsOf(result)).containsExactly(AiPlanErrorKind.UNKNOWN_STEP)
        assertThat(errorFor(result, AiPlanErrorKind.UNKNOWN_STEP).stepId).isEqualTo("kotlin-telepathy")
        assertThat(errorFor(result, AiPlanErrorKind.UNKNOWN_STEP).message).contains("kotlin-telepathy")
    }

    @Test
    fun `a step listed twice is reported once`() {
        val result = validator.validate(plan(listOf(AiStep("a"), AiStep("b"), AiStep("a"))), gap, catalog)

        assertThat(kindsOf(result)).containsExactly(AiPlanErrorKind.DUPLICATE_STEP)
        assertThat(errorFor(result, AiPlanErrorKind.DUPLICATE_STEP).message).contains("'a'")
    }

    @Test
    fun `a step the learner does not need cannot be scheduled`() {
        val result = validator.validate(plan(listOf(AiStep("a"), AiStep("d"))), gap, catalog)

        assertThat(kindsOf(result)).containsExactly(AiPlanErrorKind.STEP_NOT_REQUIRED)
        assertThat(errorFor(result, AiPlanErrorKind.STEP_NOT_REQUIRED).message)
            .contains("not something this learner still needs")
    }

    @Test
    fun `an estimate below the floor is rejected`() {
        val result = validator.validate(plan(listOf(AiStep(stepId = "a", estMinutes = 4))), gap, catalog)

        assertThat(kindsOf(result)).containsExactly(AiPlanErrorKind.ESTIMATE_OUT_OF_RANGE)
        assertThat(errorFor(result, AiPlanErrorKind.ESTIMATE_OUT_OF_RANGE).message).contains("4 minutes")
    }

    @Test
    fun `an estimate above the ceiling is rejected`() {
        val result = validator.validate(plan(listOf(AiStep(stepId = "a", estMinutes = 241))), gap, catalog)

        assertThat(kindsOf(result)).containsExactly(AiPlanErrorKind.ESTIMATE_OUT_OF_RANGE)
    }

    @Test
    fun `the estimate bounds are inclusive`() {
        val low = validator.validate(plan(listOf(AiStep(stepId = "a", estMinutes = 5))), gap, catalog)
        val high = validator.validate(plan(listOf(AiStep(stepId = "a", estMinutes = 240))), gap, catalog)

        assertThat(low).isInstanceOf(AiPlanValidationResult.Valid::class.java)
        assertThat(high).isInstanceOf(AiPlanValidationResult.Valid::class.java)
    }

    @Test
    fun `no estimate is allowed since the catalog already has one`() {
        val result = validator.validate(plan(listOf(AiStep(stepId = "a", estMinutes = null))), gap, catalog)

        assertThat(result).isInstanceOf(AiPlanValidationResult.Valid::class.java)
    }

    @Test
    fun `a step scheduled before its prerequisite is reported with both ids`() {
        val result = validator.validate(plan(listOf(AiStep("b"), AiStep("a"), AiStep("c"))), gap, catalog)

        val error = errorFor(result, AiPlanErrorKind.PREREQUISITE_OUT_OF_ORDER)
        assertThat(error.stepId).isEqualTo("b")
        assertThat(error.message).contains("'b'").contains("'a'")
    }

    @Test
    fun `a fully reversed chain reports a violation for every step that is out of order`() {
        val result = validator.validate(plan(listOf(AiStep("c"), AiStep("b"), AiStep("a"))), gap, catalog)

        assertThat(
            errorsOf(result)
                .filter { it.kind == AiPlanErrorKind.PREREQUISITE_OUT_OF_ORDER }
                .map(AiPlanError::stepId),
        ).containsExactly("c", "b")
    }

    @Test
    fun `a prerequisite the learner is cleared of does not force an order`() {
        val clearedPrerequisite =
            gap.copy(
                known = listOf(gapStep("a"), gapStep("d")),
                missing = listOf(gapStep("b"), gapStep("c")),
            )
        val result = validator.validate(plan(listOf(AiStep("b"), AiStep("c"))), clearedPrerequisite, catalog)

        assertThat(result).isInstanceOf(AiPlanValidationResult.Valid::class.java)
    }

    @Test
    fun `a prerequisite outside the plan does not force an order`() {
        val result = validator.validate(plan(listOf(AiStep("c"))), gap, catalog)

        assertThat(result).isInstanceOf(AiPlanValidationResult.Valid::class.java)
        assertThat((result as AiPlanValidationResult.Valid).omittedStepIds).containsExactly("a", "b")
    }

    @Test
    fun `a skip the gap analysis did not clear is rejected`() {
        val result =
            validator.validate(
                plan(steps = listOf(AiStep("a")), skipped = listOf(AiSkip(stepId = "b", reason = "Too hard."))),
                gap,
                catalog,
            )

        assertThat(kindsOf(result)).containsExactly(AiPlanErrorKind.SKIP_NOT_CLEARED)
        assertThat(errorFor(result, AiPlanErrorKind.SKIP_NOT_CLEARED).message).contains("still needs it")
    }

    @Test
    fun `a skip of a step that does not exist is rejected as unknown, not as unclearable`() {
        val result =
            validator.validate(
                plan(steps = listOf(AiStep("a")), skipped = listOf(AiSkip(stepId = "nope", reason = "Redundant."))),
                gap,
                catalog,
            )

        assertThat(kindsOf(result)).containsExactly(AiPlanErrorKind.UNKNOWN_SKIPPED_STEP)
    }

    @Test
    fun `a skip with a blank reason is rejected`() {
        val result =
            validator.validate(
                plan(
                    steps = listOf(AiStep("a"), AiStep("b"), AiStep("c")),
                    skipped = listOf(AiSkip(stepId = "d", reason = "   ")),
                ),
                gap,
                catalog,
            )

        assertThat(kindsOf(result)).containsExactly(AiPlanErrorKind.BLANK_SKIP_REASON)
        assertThat(errorFor(result, AiPlanErrorKind.BLANK_SKIP_REASON).message).contains("without a reason")
    }

    @Test
    fun `a skip with no reason field at all is rejected`() {
        val result =
            validator.validate(
                plan(steps = listOf(AiStep("a"), AiStep("b"), AiStep("c")), skipped = listOf(AiSkip(stepId = "d"))),
                gap,
                catalog,
            )

        assertThat(kindsOf(result)).containsExactly(AiPlanErrorKind.BLANK_SKIP_REASON)
    }

    @Test
    fun `a step that is both scheduled and skipped is a contradiction`() {
        val result =
            validator.validate(
                plan(
                    steps = listOf(AiStep("a"), AiStep("b"), AiStep("c")),
                    skipped = listOf(AiSkip(stepId = "b", reason = "Seen it.")),
                ),
                gap,
                catalog,
            )

        assertThat(kindsOf(result)).containsExactly(AiPlanErrorKind.CONTRADICTORY_STEP)
    }

    @Test
    fun `a step skipped twice is reported once`() {
        val result =
            validator.validate(
                plan(
                    steps = listOf(AiStep("a"), AiStep("b"), AiStep("c")),
                    skipped =
                        listOf(
                            AiSkip(stepId = "d", reason = "Known."),
                            AiSkip(stepId = "d", reason = "Also known."),
                        ),
                ),
                gap,
                catalog,
            )

        assertThat(kindsOf(result)).containsExactly(AiPlanErrorKind.DUPLICATE_SKIPPED_STEP)
    }

    @Test
    fun `an empty plan is rejected when steps remain`() {
        val result = validator.validate(plan(emptyList()), gap, catalog)

        assertThat(kindsOf(result)).containsExactly(AiPlanErrorKind.EMPTY_PLAN)
        assertThat(errorFor(result, AiPlanErrorKind.EMPTY_PLAN).message).contains("3").contains("'a'")
    }

    @Test
    fun `an empty plan is allowed when nothing remains`() {
        val nothingLeft =
            GapResult(
                required = emptyList(),
                known = listOf(gapStep("d")),
                skippable = emptyList(),
                missing = emptyList(),
            )

        val result = validator.validate(plan(emptyList()), nothingLeft, catalog)

        assertThat(result).isInstanceOf(AiPlanValidationResult.Valid::class.java)
    }

    @Test
    fun `a missing steps list is treated as an empty plan`() {
        val result = validator.validate(AiPlan(steps = null, skipped = null), gap, catalog)

        assertThat(kindsOf(result)).containsExactly(AiPlanErrorKind.EMPTY_PLAN)
    }

    @Test
    fun `every error message is readable and names what went wrong`() {
        val result =
            validator.validate(
                plan(
                    steps = listOf(AiStep("ghost"), AiStep(stepId = "c", estMinutes = 999), AiStep("b"), AiStep("a")),
                    skipped = listOf(AiSkip(stepId = "b")),
                ),
                gap,
                catalog,
            )

        val errors = errorsOf(result)
        assertThat(errors).isNotEmpty
        assertThat(errors).allMatch { it.message.isNotBlank() && it.message.length > 20 }
        assertThat(errors.map(AiPlanError::kind))
            .contains(
                AiPlanErrorKind.UNKNOWN_STEP,
                AiPlanErrorKind.ESTIMATE_OUT_OF_RANGE,
                AiPlanErrorKind.PREREQUISITE_OUT_OF_ORDER,
                AiPlanErrorKind.CONTRADICTORY_STEP,
                AiPlanErrorKind.BLANK_SKIP_REASON,
            )
    }
}
