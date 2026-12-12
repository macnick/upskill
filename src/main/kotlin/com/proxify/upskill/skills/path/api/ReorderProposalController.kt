package com.proxify.upskill.skills.path.api

import com.proxify.upskill.skills.path.ReorderDecision
import com.proxify.upskill.skills.path.ReorderProposalService
import jakarta.validation.Valid
import org.springframework.http.MediaType
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import java.util.UUID

/**
 * Argues with the learner about the order of their path.
 *
 * The route hangs off the path it proposes to change, and is a POST with the proposal in the body: it
 * is a question to a service, not a resource a client could PUT, and it may or may not change
 * anything. The response carries the verdict, the reasoning, and whether the path actually moved, so
 * a client never has to re-read the path to find out what happened.
 */
@RestController
@RequestMapping("/api/profiles", produces = [MediaType.APPLICATION_JSON_VALUE])
class ReorderProposalController(
    private val service: ReorderProposalService,
) {
    /** Judges the proposal to move a step of [id]'s path, applying it if the answer is yes. */
    @PostMapping("/{id}/path/reorder-proposal", consumes = [MediaType.APPLICATION_JSON_VALUE])
    fun propose(
        @PathVariable id: UUID,
        @Valid @RequestBody request: ReorderProposalRequest,
    ): ReorderProposalResponse {
        val decision = service.propose(id, request.stepId, request.newPosition)
        return responseOf(request, decision)
    }

    private fun responseOf(
        request: ReorderProposalRequest,
        decision: ReorderDecision,
    ): ReorderProposalResponse =
        ReorderProposalResponse(
            stepId = request.stepId,
            requestedPosition = request.newPosition,
            verdict = decision.verdict.name,
            explanation = decision.explanation,
            applied = decision.applied,
            notice = decision.notice,
        )
}
