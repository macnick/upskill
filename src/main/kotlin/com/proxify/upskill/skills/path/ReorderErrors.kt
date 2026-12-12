package com.proxify.upskill.skills.path

import java.util.UUID

/**
 * Domain failures of the reorder proposal, rendered as RFC 9457 problem responses by the advice.
 *
 * Both failures are about one step of one profile's path, so the two ids every response has to name
 * live on the base - the same shape [ProgressException][com.proxify.upskill.skills.progress.ProgressException]
 * uses, which is what lets a single handler cover the family and an added failure inherit the ids for
 * free.
 */
sealed class ReorderException(
    val profileId: UUID,
    val stepId: String,
    message: String,
) : RuntimeException(message)

/**
 * The proposal cannot be carried out as it stands: a position outside the path, a "move" to where the
 * step already is, or a move that would displace finished work.
 *
 * A 400 rather than a REJECT verdict, because the learner asked for something impossible and the rules
 * are not passing judgement on the *idea*. [fieldName] names the request field to change, so the
 * response has the same shape a Bean Validation failure has.
 */
class ReorderValidationException(
    profileId: UUID,
    stepId: String,
    message: String,
    val fieldName: String,
) : ReorderException(profileId, stepId, message)

/** The step to move is not scheduled in this profile's path, so there is nothing to move. */
class ReorderStepNotFoundException(
    profileId: UUID,
    stepId: String,
) : ReorderException(
        profileId,
        stepId,
        "Step '$stepId' is not scheduled in the path for profile $profileId, so it cannot be moved",
    )
