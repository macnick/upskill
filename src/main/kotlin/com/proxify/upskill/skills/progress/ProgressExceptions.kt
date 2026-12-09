package com.proxify.upskill.skills.progress

import java.util.UUID

/**
 * Domain failures of the progress feature, rendered as RFC 9457 problem responses by the advice.
 *
 * Both failures are about one step of one profile's path, so the two ids every response has to name
 * live on the base: that is what lets a single handler cover the family, and what an added failure
 * inherits for free.
 */
sealed class ProgressException(
    val profileId: UUID,
    val stepId: String,
    message: String,
) : RuntimeException(message)

/** The step is not scheduled in this profile's path, so it cannot be marked done. */
class StepNotFoundException(
    profileId: UUID,
    stepId: String,
) : ProgressException(profileId, stepId, "Step '$stepId' is not scheduled in the path for profile $profileId")

/**
 * The learner cannot record this step yet: a step that comes before it in the path is still TODO.
 *
 * [pendingStepIds] are always steps of the same path. A prerequisite the path does not contain was
 * already satisfied when the path was planned, so it never appears here.
 */
class PrerequisitesIncompleteException(
    profileId: UUID,
    stepId: String,
    val pendingStepIds: List<String>,
) : ProgressException(
        profileId,
        stepId,
        "Step '$stepId' cannot be completed before ${pendingStepIds.joinToString()} is done",
    )
