package com.proxify.upskill.skills.profile

import com.proxify.upskill.skills.catalog.SkillTaxonomy
import com.proxify.upskill.skills.profile.api.CreateProfileRequest
import com.proxify.upskill.skills.profile.api.ProfileResponse
import com.proxify.upskill.skills.profile.api.ProfileSkillReference
import com.proxify.upskill.skills.profile.api.SkillAssessmentResponse
import com.proxify.upskill.skills.profile.persistence.ProfileRepository
import org.springframework.stereotype.Service
import java.time.Clock
import java.time.Instant
import java.util.UUID

/**
 * Creates and reads skill profiles. Beyond Bean Validation on the request shape, it verifies that
 * every referenced skill id exists in the taxonomy and that no skill is assessed twice.
 */
@Service
class ProfileService(
    private val repository: ProfileRepository,
    private val taxonomy: SkillTaxonomy,
    private val clock: Clock,
) {
    fun create(request: CreateProfileRequest): SkillProfile = create(UUID.randomUUID(), request)

    /**
     * Creates the profile under the caller's [id] rather than a generated one.
     *
     * The one-argument [create] is right for the API, where the server owns identifiers. Seeding needs the
     * other variant: a demo persona that got a fresh UUID on every boot could not be reopened by a
     * documented link, and re-running the seeder would accumulate a copy of the same learner each time
     * instead of noticing the first one is already there.
     */
    fun create(
        id: UUID,
        request: CreateProfileRequest,
    ): SkillProfile {
        val skillIds = request.skills.map { it.skillId }
        val targetIds = request.goal.targetSkillIds
        rejectUnknown(skillIds + targetIds)
        rejectDuplicates(skillIds)

        val goal =
            LearningGoal(
                type = request.goal.type,
                label = request.goal.label.trim(),
                targetSkillIds = targetIds.toList(),
                minutesPerDay = request.goal.minutesPerDay,
            )
        val skills = request.skills.map { SkillAssessment(skillId = it.skillId, level = it.level, years = it.years) }
        val profile =
            SkillProfile(
                id = id,
                createdAt = Instant.now(clock),
                goal = goal,
                skills = skills,
            )
        return repository.insert(profile)
    }

    fun get(id: UUID): SkillProfile = repository.findByIdOrThrow(id)

    /** The stored profile, or null when [id] was never created. */
    fun find(id: UUID): SkillProfile? = repository.findByIdOrNull(id)

    /**
     * The most recently created profiles, newest first.
     *
     * The service layer exists so callers never reach past it at the repository, and a picker needs
     * exactly this. [limit] is required rather than defaulted so no caller accidentally turns the
     * endpoint into a full table scan.
     */
    fun list(limit: Int): List<SkillProfile> {
        require(limit in MIN_LIST_LIMIT..MAX_LIST_LIMIT) {
            "limit must be in $MIN_LIST_LIMIT..$MAX_LIST_LIMIT, was $limit"
        }
        return repository.findRecent(limit)
    }

    /** Maps to the API shape, resolving each assessed skill's name from the taxonomy. */
    fun toResponse(profile: SkillProfile): ProfileResponse =
        ProfileResponse(
            id = profile.id.toString(),
            createdAt = profile.createdAt,
            goalType = profile.goal.type.name,
            goalLabel = profile.goal.label,
            targetSkills = profile.goal.targetSkillIds.map(::skillReference),
            minutesPerDay = profile.goal.minutesPerDay,
            skills =
                profile.skills.map {
                    SkillAssessmentResponse(
                        skillId = it.skillId,
                        name = skillName(it.skillId),
                        level = it.level,
                        years = it.years,
                    )
                },
        )

    private fun rejectUnknown(ids: Collection<Int>) {
        val unknown = ids.filterNot { taxonomy.byId(it) != null }.distinct()
        if (unknown.isNotEmpty()) {
            throw UnknownSkillException(unknown.toSet(), context = "not present in the skill taxonomy")
        }
    }

    private fun rejectDuplicates(ids: List<Int>) {
        val duplicates =
            ids
                .groupingBy { it }
                .eachCount()
                .filterValues { it > 1 }
                .keys
        if (duplicates.isNotEmpty()) {
            throw DuplicateSkillIdsException(duplicates.toSet())
        }
    }

    private fun skillName(skillId: Int): String = taxonomy.byId(skillId)?.name ?: "Skill $skillId"

    private fun skillReference(skillId: Int): ProfileSkillReference = ProfileSkillReference(skillId, skillName(skillId))

    companion object {
        const val MIN_LIST_LIMIT = 1
        const val MAX_LIST_LIMIT = 100
    }
}
