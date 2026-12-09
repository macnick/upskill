package com.proxify.upskill.skills.path

import java.util.UUID

/** A profile exists but no learning path has been generated for it yet. */
class PathNotFoundException(
    val profileId: UUID,
) : RuntimeException("No learning path generated for profile $profileId")
