package com.proxify.upskill.skills.path

import com.proxify.upskill.skills.catalog.LearningStep
import com.proxify.upskill.skills.catalog.StepCatalog
import com.proxify.upskill.skills.gap.GapResult
import com.proxify.upskill.skills.gap.GapStep

/**
 * Applies the validation rules to one parsed plan.
 *
 * This object owns the three inputs - the plan, the learner's gap, the curriculum - and hands them
 * to the two rule families, [ScheduledStepRules] for what the plan puts in front of the learner and
 * [SkippedStepRules] for what it leaves out. Keeping them as objects rather than free functions is
 * what lets each rule read as the sentence it enforces instead of a signature that repeats the same
 * three collaborators five times.
 *
 * All state is derived once at construction and never mutated, so [check] is deterministic and safe
 * to call per request.
 */
internal class AiPlanRules(
    private val plan: AiPlan,
    private val gap: GapResult,
    private val catalog: StepCatalog,
) {
    /** The steps the plan schedules, in the order it gives them; order is part of the answer. */
    private val steps: List<AiStep> = plan.steps.orEmpty()

    /** Ids the plan schedules; a prerequisite constrains the order only when it is in here. */
    private val scheduled: Set<String> = steps.mapNotNull(AiStep::stepId).toSet()

    fun check(): AiPlanValidationResult {
        if (steps.isEmpty()) {
            return emptyPlanResult()
        }
        val errors =
            ScheduledStepRules(steps, gap, catalog).checkAll() +
                SkippedStepRules(plan.skipped.orEmpty(), scheduled, gap, catalog).checkAll()
        return if (errors.isEmpty()) {
            AiPlanValidationResult.Valid(plan = plan, omittedStepIds = omitted())
        } else {
            AiPlanValidationResult.Invalid(errors)
        }
    }

    /** A plan with no steps is only sound when there was nothing left to do. */
    private fun emptyPlanResult(): AiPlanValidationResult =
        if (gap.missing.isEmpty()) {
            AiPlanValidationResult.Valid(plan = plan)
        } else {
            val first = gap.missing.first().stepId
            AiPlanValidationResult.Invalid(
                listOf(
                    AiPlanError(
                        kind = AiPlanErrorKind.EMPTY_PLAN,
                        stepId = first,
                        message =
                            "The plan schedules no steps, but the learner still has " +
                                "${gap.missing.size} to do, starting with '$first'.",
                    ),
                ),
            )
        }

    /** Still-needed steps the plan neither scheduled nor explained away. */
    private fun omitted(): List<String> = gap.missing.map(GapStep::stepId).filterNot(scheduled::contains)
}

/**
 * Rules about the steps a plan schedules: that they exist, are needed, are estimated sensibly, and
 * come after what they depend on.
 *
 * A step the catalog has never heard of reports one error and nothing else. Layering "not required"
 * and "out of order" on top of the same hallucination would turn one mistake into four, and a
 * re-prompt that lists four ways to be wrong about one step teaches the model nothing.
 */
private class ScheduledStepRules(
    private val steps: List<AiStep>,
    private val gap: GapResult,
    private val catalog: StepCatalog,
) {
    private val scheduled: Set<String> = steps.mapNotNull(AiStep::stepId).toSet()

    fun checkAll(): List<AiPlanError> = steps.flatMapIndexed(::stepErrors)

    private fun stepErrors(
        index: Int,
        step: AiStep,
    ): List<AiPlanError> {
        val id = step.stepId
        val catalogStep = id?.let(catalog::byId)
        return when {
            id.isNullOrBlank() ->
                listOf(
                    AiPlanError(AiPlanErrorKind.UNKNOWN_STEP, null, "The plan has a step with no id."),
                )

            catalogStep == null ->
                listOf(
                    AiPlanError(AiPlanErrorKind.UNKNOWN_STEP, id, "Step '$id' is not in the curriculum."),
                )

            else ->
                estimateErrors(step, id) + duplicateErrors(id, index) + requiredErrors(id) +
                    orderErrors(catalogStep, index)
        }
    }

    /** A missing estimate is legal - the catalog already has one; an out-of-range one is a mistake. */
    private fun estimateErrors(
        step: AiStep,
        id: String,
    ): List<AiPlanError> {
        val minutes = step.estMinutes
        return when {
            minutes == null || minutes in StepCatalog.MIN_EST_MINUTES..StepCatalog.MAX_EST_MINUTES -> emptyList()
            else ->
                listOf(
                    AiPlanError(
                        kind = AiPlanErrorKind.ESTIMATE_OUT_OF_RANGE,
                        stepId = id,
                        message =
                            "Step '$id' is estimated at $minutes minutes, outside " +
                                "${StepCatalog.MIN_EST_MINUTES}..${StepCatalog.MAX_EST_MINUTES}.",
                    ),
                )
        }
    }

    /** Reported on the second and later copies, so one duplicate yields exactly one message. */
    private fun duplicateErrors(
        id: String,
        index: Int,
    ): List<AiPlanError> =
        when (firstIndexOf(id)) {
            index -> emptyList()
            else ->
                listOf(
                    AiPlanError(AiPlanErrorKind.DUPLICATE_STEP, id, "Step '$id' appears more than once in the plan."),
                )
        }

    private fun requiredErrors(id: String): List<AiPlanError> =
        when (gap.missing.any { it.stepId == id }) {
            true -> emptyList()
            else ->
                listOf(
                    AiPlanError(
                        kind = AiPlanErrorKind.STEP_NOT_REQUIRED,
                        stepId = id,
                        message = "Step '$id' is not something this learner still needs, so it cannot be scheduled.",
                    ),
                )
        }

    /**
     * Flags a step scheduled before a prerequisite the plan also schedules.
     *
     * Only scheduled prerequisites count: one the learner knows, one the catalog clears, and one the
     * goal never asked for are all already satisfied. That is the same rule
     * [FallbackPathPlanner] orders by and the reason D12 gives for it - demanding a step nobody was
     * given would lock the steps behind it.
     */
    private fun orderErrors(
        catalogStep: LearningStep,
        index: Int,
    ): List<AiPlanError> {
        val blockedBy = catalogStep.prerequisites.firstOrNull { it in scheduled && firstIndexOf(it) > index }
        return when (blockedBy) {
            null -> emptyList()
            else ->
                listOf(
                    AiPlanError(
                        kind = AiPlanErrorKind.PREREQUISITE_OUT_OF_ORDER,
                        stepId = catalogStep.id,
                        message =
                            "Step '${catalogStep.id}' comes before its prerequisite '$blockedBy', " +
                                "which the plan puts later.",
                    ),
                )
        }
    }

    /** Position of the first entry with [id], or -1. The plan is a list, so its order is data. */
    private fun firstIndexOf(id: String): Int = steps.indexOfFirst { it.stepId == id }
}

/**
 * Rules about the steps a plan leaves out.
 *
 * Skipping is the more dangerous half of a plan, because an omission looks like a decision from the
 * outside whether it was one or not. So a skip must name a step the gap analysis actually cleared,
 * must not contradict the schedule, and must carry the reason the learner is owed.
 */
private class SkippedStepRules(
    private val skipped: List<AiSkip>,
    private val scheduled: Set<String>,
    gap: GapResult,
    private val catalog: StepCatalog,
) {
    /** Ids the learner is cleared of, so a plan may skip them without further justification. */
    private val cleared: Set<String> = (gap.known + gap.skippable).map(GapStep::stepId).toSet()

    fun checkAll(): List<AiPlanError> = skipped.flatMapIndexed(::skipErrors)

    private fun skipErrors(
        index: Int,
        skip: AiSkip,
    ): List<AiPlanError> {
        val id = skip.stepId
        return when {
            id.isNullOrBlank() ->
                listOf(
                    AiPlanError(AiPlanErrorKind.UNKNOWN_SKIPPED_STEP, null, "The plan has a skip with no id."),
                )

            else -> listOfNotNull(statusError(id), blankReasonError(id, skip), duplicateError(id, index))
        }
    }

    /**
     * Which skip rule applies, if any.
     *
     * A step the plan also schedules is a contradiction *first*: the two lists cannot both be right
     * about the same step, and that is far more useful to report than "you did not clear it".
     */
    private fun statusError(id: String): AiPlanError? =
        when {
            id in scheduled ->
                skipError(
                    AiPlanErrorKind.CONTRADICTORY_STEP,
                    id,
                    "Step '$id' is both scheduled and skipped.",
                )

            cleared.contains(id) -> null
            catalog.byId(id) == null ->
                skipError(
                    AiPlanErrorKind.UNKNOWN_SKIPPED_STEP,
                    id,
                    "Skipped step '$id' is not in the curriculum.",
                )

            else ->
                skipError(
                    AiPlanErrorKind.SKIP_NOT_CLEARED,
                    id,
                    "Step '$id' cannot be skipped: this learner still needs it.",
                )
        }

    private fun blankReasonError(
        id: String,
        skip: AiSkip,
    ): AiPlanError? =
        when (skip.reason.isNullOrBlank()) {
            true -> skipError(AiPlanErrorKind.BLANK_SKIP_REASON, id, "Step '$id' is skipped without a reason.")
            else -> null
        }

    private fun duplicateError(
        id: String,
        index: Int,
    ): AiPlanError? =
        when (skipped.indexOfFirst { it.stepId == id }) {
            index -> null
            else -> skipError(AiPlanErrorKind.DUPLICATE_SKIPPED_STEP, id, "Step '$id' is skipped more than once.")
        }

    private fun skipError(
        kind: AiPlanErrorKind,
        stepId: String,
        message: String,
    ): AiPlanError = AiPlanError(kind, stepId, message)
}
