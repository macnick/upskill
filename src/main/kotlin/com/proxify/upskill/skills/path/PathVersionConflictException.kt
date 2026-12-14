package com.proxify.upskill.skills.path

import java.util.UUID

/**
 * The path was changed by another request between being read and being written back.
 *
 * Writes to a stored path are compare-and-swap on a row version (Decision D22), so this fails loudly
 * rather than letting the later request overwrite the earlier one. Marking progress retries once on
 * its own - re-reading first, because marking a step done twice is harmless - and the operations
 * that carry a learner's judgement (re-planning, re-ordering) surface it instead: re-running one of
 * those blindly could act on a path its author never saw.
 */
class PathVersionConflictException(
    val profileId: UUID,
    cause: Throwable? = null,
) : RuntimeException("The learning path of profile $profileId changed underneath this request", cause)
