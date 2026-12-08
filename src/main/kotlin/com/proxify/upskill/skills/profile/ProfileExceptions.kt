package com.proxify.upskill.skills.profile

import java.util.UUID

/** Domain failures the API renders as RFC 9457 problem responses. */
sealed class ProfileException(
    message: String,
) : RuntimeException(message)

/** A skill id that the taxonomy does not contain. */
class UnknownSkillException(
    val skillIds: Set<Int>,
    context: String,
) : ProfileException("Unknown skill id(s) $skillIds $context")

/** The same skill assessed more than once in one request. */
class DuplicateSkillIdsException(
    val skillIds: Set<Int>,
) : ProfileException("Duplicate skill ids: $skillIds")

/** No stored profile has this id. */
class ProfileNotFoundException(
    val profileId: UUID,
) : ProfileException("No profile found for id $profileId")
