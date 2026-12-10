package com.proxify.upskill.skills.path

import com.proxify.upskill.skills.catalog.StepCatalog
import com.proxify.upskill.skills.gap.GapResult
import org.springframework.stereotype.Component

/**
 * Checks a parsed [AiPlan] against the curriculum and the gap analysis before anything acts on it.
 *
 * A model can name a step that does not exist, schedule a capstone before its prerequisite, or
 * invent a reason to skip something the learner plainly still needs. Each of those is a readable
 * [AiPlanError], and every rule reports all of its violations rather than the first, because a
 * re-prompt that surfaces one defect per model call costs a call per defect.
 *
 * The rules themselves live in [AiPlanRules]; like the parser this stays a pure function of its
 * three arguments, so it needs no Spring context, storage or clock to test.
 */
@Component
class AiPlanValidator {
    /**
     * Validates [plan] against the curriculum in [catalog] and the learner's [gap].
     *
     * A [AiPlanValidationResult.Valid] also carries the still-needed steps the plan left out; an
     * [AiPlanValidationResult.Invalid] lists every rule the plan broke, in the order the plan hit
     * them.
     */
    fun validate(
        plan: AiPlan,
        gap: GapResult,
        catalog: StepCatalog,
    ): AiPlanValidationResult = AiPlanRules(plan, gap, catalog).check()
}
