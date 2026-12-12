package com.proxify.upskill.skills.path

import com.proxify.upskill.skills.catalog.StepCatalog

/**
 * The rules that settle a proposed move without a model.
 *
 * Two different things happen here, and the difference is what makes the endpoint worth having.
 * [evaluate] first sets aside proposals that cannot be carried out at all - a position outside the
 * path, a "move" to where the step already sits, a move that would displace finished work. Those
 * become a 400 rather than a verdict: the learner asked for something impossible, and REJECT would
 * wrongly imply the rules thought the *idea* was bad. It then performs the move and asks the one
 * question that has a right answer - does anything the learner still has to do now come later than the
 * step that needs it? A move that fails is refused by the rules, in code, whatever a model might say,
 * which is precisely why a model is never asked about it.
 *
 * Prerequisites use the same leniency as re-planning (see
 * [Replanner][com.proxify.upskill.skills.progress.Replanner] and Decision D12): satisfied once DONE,
 * ignored when the requirement was never part of this path. So the rule reads "no requirement you
 * still have to do may end up behind the step that needs it", not "everything must precede
 * everything" - on the default curriculum seven of a Python developer's twenty-nine steps sit behind
 * requirements that are not in their path at all, and a stricter reading would refuse almost any move.
 *
 * Every sentence this object decides to say lives in [ReorderReasons].
 */
internal object ReorderRules {
    /**
     * Judges [stepId] moving to [newPosition] within [path].
     *
     * The caller has established that the step belongs to the path - an unknown id is reported by
     * [ReorderProposalService] before this is reached.
     */
    fun evaluate(
        path: StoredPath,
        stepId: String,
        newPosition: Int,
        catalog: StepCatalog,
    ): ReorderOutcome {
        val from = path.steps.indexOfFirst { it.stepId == stepId }
        notAMove(path, stepId, from, newPosition)?.let { return ReorderOutcome.Invalid(it.text, it.fieldName) }

        val candidate = moved(path.steps.map(ScheduledStep::stepId), from, newPosition)
        return blockers(candidate, path, catalog)
            .takeIf { it.isNotEmpty() }
            ?.let { ReorderOutcome.Rejected(ReorderReasons.brokenPrerequisites(it)) }
            ?: ReorderOutcome.Passed(candidate)
    }

    /** Reorders [order] so the element at [from] lands at [to], as if lifted out and re-inserted. */
    fun moved(
        order: List<String>,
        from: Int,
        to: Int,
    ): List<String> {
        val step = order[from]
        val without = order.filterIndexed { index, _ -> index != from }
        return without.subList(0, to) + step + without.subList(to, without.size)
    }

    /**
     * Requirements that would sit at or after the step needing them in [order].
     *
     * A finished step is never reported: it has been done, so its position no longer teaches anything,
     * and rearranging the steps around it cannot un-teach it. A requirement outside the path is not
     * reported either, because nothing in this path will ever arrive to satisfy it.
     */
    fun blockers(
        order: List<String>,
        path: StoredPath,
        catalog: StepCatalog,
    ): List<BlockingRequirement> {
        val positions = order.withIndex().associate { (index, id) -> id to index }
        val done = path.steps.filter { it.status == StepStatus.DONE }.mapTo(mutableSetOf()) { it.stepId }
        return order.flatMap { stepId -> blockersOf(stepId, positions, done, catalog) }
    }

    private fun blockersOf(
        stepId: String,
        positions: Map<String, Int>,
        done: Set<String>,
        catalog: StepCatalog,
    ): List<BlockingRequirement> {
        if (stepId in done) return emptyList()
        val after = positions.getValue(stepId)
        return (catalog.byId(stepId)?.prerequisites ?: emptyList()).mapNotNull { prerequisiteId ->
            blockerAt(stepId, prerequisiteId, positions, done, after)
        }
    }

    private fun blockerAt(
        stepId: String,
        prerequisiteId: String,
        positions: Map<String, Int>,
        done: Set<String>,
        stepPosition: Int,
    ): BlockingRequirement? {
        val position = prerequisiteId.takeIf { it !in done }?.let(positions::get)
        return position
            ?.takeIf { it >= stepPosition }
            ?.let { BlockingRequirement(stepId, prerequisiteId, it, stepPosition) }
    }

    /**
     * Why this proposal cannot be carried out, or null if it can.
     *
     * The rule about finished work is about *crossing* it, not about landing on it. Lifting a step out
     * and re-inserting it shifts every step in between, so a move from position 10 to position 1 would
     * slide finished steps along with the rest; completed work holds the place it earned, exactly as in
     * re-planning. The positions between a step and the nearest finished step in each direction are
     * therefore the whole space a learner can move within, which in practice is the run of steps still
     * to do.
     */
    private fun notAMove(
        path: StoredPath,
        stepId: String,
        from: Int,
        newPosition: Int,
    ): NotAMove? {
        val size = path.steps.size
        return when {
            newPosition !in 0 until size -> NotAMove("newPosition", ReorderReasons.outsidePath(size, newPosition))
            path.steps[from].status == StepStatus.DONE -> NotAMove("stepId", ReorderReasons.alreadyDone(stepId))
            newPosition == from -> NotAMove("newPosition", ReorderReasons.alreadyThere(stepId, from))
            else -> crossingFinishedWork(path, from, newPosition)
        }
    }

    private fun crossingFinishedWork(
        path: StoredPath,
        from: Int,
        newPosition: Int,
    ): NotAMove? {
        val span = if (newPosition < from) newPosition until from else (from + 1)..newPosition
        val finished =
            path.steps
                .filterIndexed { index, step -> index in span && step.status == StepStatus.DONE }
                .map { it.stepId }
        return finished
            .takeIf { it.isNotEmpty() }
            ?.let { NotAMove("newPosition", ReorderReasons.crossingFinished(it, newPosition)) }
    }

    /** A proposal that cannot be carried out. [fieldName] is the request field the learner should fix. */
    private data class NotAMove(
        val fieldName: String,
        val text: String,
    )
}

/** A requirement that would land behind the step that needs it. */
internal data class BlockingRequirement(
    val stepId: String,
    val prerequisiteId: String,
    val prerequisitePosition: Int,
    val stepPosition: Int,
)

/** What the rules made of a proposal, before any model is involved. */
internal sealed interface ReorderOutcome {
    /** The request cannot be carried out. [fieldName] names the field to fix. */
    data class Invalid(
        val error: String,
        val fieldName: String,
    ) : ReorderOutcome

    /** A move the rules refuse: a requirement would come after the step needing it. */
    data class Rejected(
        val reason: String,
    ) : ReorderOutcome

    /** A move the rules allow. [order] is the path's step ids as they would stand after it. */
    data class Passed(
        val order: List<String>,
    ) : ReorderOutcome
}
