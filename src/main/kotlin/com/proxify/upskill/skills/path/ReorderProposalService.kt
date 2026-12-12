package com.proxify.upskill.skills.path

import com.proxify.upskill.skills.catalog.StepCatalog
import com.proxify.upskill.skills.path.persistence.PathRepository
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import java.util.UUID

/**
 * Answers "should I move this step here?" and, when the answer is yes, moves it.
 *
 * The order of work is the whole design. [ReorderRules] run first, in code: whether a move breaks a
 * prerequisite has a right answer, and a service that spent a model call on a fact it can compute
 * would both cost the request and risk a confident wrong answer overruling a certain right one. Only a
 * move the rules permit reaches the model, and only for the thing the rules cannot know - whether the
 * move is a *good idea* for learning. So a model can veto a move, and can never cause one that the
 * rules forbid; and where the model declines to answer at all, the permitted move goes ahead.
 *
 * That last choice deserves its reason. Falling back to REJECT on an outage would make an
 * unavailable model a gatekeeper over a learner's own path, refusing moves that break nothing and
 * offering no way to make them. Falling back to ACCEPT keeps the model's real authority - it can
 * stop a move it has actually considered - and confines the outage to the thing an outage can actually
 * cost, which is advice. The reply always says which happened, in
 * [notice][ReorderDecision.notice]: a learner is owed to know whether a coach disagreed with them or
 * simply never turned up.
 *
 * A proposal that cannot be honoured at all arrives as an exception rather than a verdict: an
 * out-of-range position, a move that would change nothing, and a move that would displace finished
 * work are bad requests, not rejected ideas, and dressing them up as the model's opinion would be
 * untrue to both.
 */
@Service
class ReorderProposalService(
    private val pathService: PathService,
    private val repository: PathRepository,
    private val consultant: ReorderConsultant,
    private val catalog: StepCatalog,
) {
    private val log = LoggerFactory.getLogger(ReorderProposalService::class.java)

    /**
     * Judges the proposal to move [stepId] to [newPosition] in the path of [profileId], applying and
     * persisting the move when the verdict is [ReorderVerdict.ACCEPT].
     *
     * @throws PathNotFoundException if the profile has no path yet
     * @throws ReorderStepNotFoundException if [stepId] is not scheduled in that path
     * @throws ReorderValidationException if the proposal cannot be carried out as it stands
     */
    fun propose(
        profileId: UUID,
        stepId: String,
        newPosition: Int,
    ): ReorderDecision {
        val path = pathService.get(profileId)
        if (path.steps.none { it.stepId == stepId }) {
            throw ReorderStepNotFoundException(profileId, stepId)
        }
        val outcome = ReorderRules.evaluate(path, stepId, newPosition, catalog)
        return when (outcome) {
            is ReorderOutcome.Invalid -> throw ReorderValidationException(profileId, stepId, outcome)
            is ReorderOutcome.Rejected -> rulesRejected(outcome)
            is ReorderOutcome.Passed -> applyAdvice(path, stepId, newPosition, outcome.order)
        }
    }

    private fun ReorderValidationException(
        profileId: UUID,
        stepId: String,
        outcome: ReorderOutcome.Invalid,
    ): ReorderValidationException = ReorderValidationException(profileId, stepId, outcome.error, outcome.fieldName)

    /** The rules refused a move, and there is nothing a model could add to that. */
    private fun rulesRejected(outcome: ReorderOutcome.Rejected): ReorderDecision =
        ReorderDecision(
            verdict = ReorderVerdict.REJECT,
            explanation = outcome.reason,
            applied = false,
            notice = ReorderReasons.RULES_DECIDED,
        )

    /**
     * Acts on what the model made of a move the rules allowed: apply it on ACCEPT, leave it alone on
     * REJECT, and apply it with a notice when no opinion was had.
     */
    private fun applyAdvice(
        path: StoredPath,
        stepId: String,
        newPosition: Int,
        order: List<String>,
    ): ReorderDecision =
        when (val advice = consultant.consult(path.profileId, path, stepId, newPosition, order)) {
            is ReorderAdvice.Said -> decided(path, order, advice)
            is ReorderAdvice.ModelAbsent -> withoutModel(path, order, advice.reason)
            is ReorderAdvice.Undecidable -> withoutModel(path, order, advice.reason)
        }

    private fun decided(
        path: StoredPath,
        order: List<String>,
        said: ReorderAdvice.Said,
    ): ReorderDecision {
        if (said.verdict == ReorderVerdict.REJECT) {
            return ReorderDecision(ReorderVerdict.REJECT, said.explanation, applied = false)
        }
        repository.update(reordered(path, order))
        return ReorderDecision(ReorderVerdict.ACCEPT, said.explanation, applied = true)
    }

    /**
     * The move the rules allowed and nobody objected to: applied, on the rules' own authority, with
     * [reason] quoted so the learner reads the real explanation of the silence rather than a
     * paraphrase of it.
     */
    private fun withoutModel(
        path: StoredPath,
        order: List<String>,
        reason: String,
    ): ReorderDecision {
        log.warn("Reorder applied on the rules alone, without a model: {}", reason)
        repository.update(reordered(path, order))
        return ReorderDecision(
            verdict = ReorderVerdict.ACCEPT,
            explanation = ReorderReasons.RULES_ACCEPT,
            applied = true,
            notice = "No model was available to argue about this move, so the rules decided it: $reason",
        )
    }

    /** Rewrites [path]'s steps in [order]; each step keeps its own status, reason and origin. */
    private fun reordered(
        path: StoredPath,
        order: List<String>,
    ): StoredPath {
        val byId = path.steps.associateBy(ScheduledStep::stepId)
        return path.copy(steps = order.map { byId.getValue(it) })
    }
}
