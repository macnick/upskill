package com.proxify.upskill.skills.path.api

import jakarta.validation.constraints.Min
import jakarta.validation.constraints.NotNull
import jakarta.validation.constraints.Size

private const val MAX_STEP_ID_LENGTH = 80

/**
 * Payload accepted by `POST /api/profiles/{id}/path/reorder-proposal`.
 *
 * [stepId] is the step to move and [newPosition] the index it should end up at, counting from 0 in
 * the path as it stands now. The upper bound on the position is deliberately *not* a constraint here:
 * the honest maximum is this profile's path length, which the request cannot know, and a `@Max` on a
 * made-up ceiling would reject a legal move on a long path while claiming to validate. Asking for a
 * position that does not exist is answered by the service with a message naming the path's real size.
 */
data class ReorderProposalRequest(
    @field:NotNull
    @field:Size(min = 1, max = MAX_STEP_ID_LENGTH)
    val stepId: String,
    @field:Min(0)
    val newPosition: Int,
)
