package com.proxify.upskill.skills.profile.persistence

import com.proxify.upskill.skills.catalog.GoalType
import com.proxify.upskill.skills.profile.LearningGoal
import com.proxify.upskill.skills.profile.ProfileNotFoundException
import com.proxify.upskill.skills.profile.SkillAssessment
import com.proxify.upskill.skills.profile.SkillProfile
import org.springframework.data.domain.Sort
import org.springframework.data.jdbc.core.JdbcAggregateTemplate
import org.springframework.stereotype.Repository
import tools.jackson.core.JacksonException
import tools.jackson.core.type.TypeReference
import tools.jackson.databind.json.JsonMapper
import java.util.UUID

/**
 * Stores [SkillProfile] aggregates as single rows and translates failures from Jackson into
 * [IllegalStateException]s because a stored profile that cannot be read is a server fault.
 */
@Repository
class ProfileRepository(
    private val template: JdbcAggregateTemplate,
    private val mapper: JsonMapper,
) {
    /**
     * Inserts a new aggregate. The caller assigns the id, so this cannot be a `save`: Spring Data
     * treats an entity whose id is already set as existing and would try to update zero rows.
     */
    fun insert(profile: SkillProfile): SkillProfile {
        template.insert(profile.toEntity())
        return profile
    }

    fun findByIdOrThrow(id: UUID): SkillProfile = findByIdOrNull(id) ?: throw ProfileNotFoundException(id)

    fun findByIdOrNull(id: UUID): SkillProfile? {
        val entity = template.findById(id, SkillProfileEntity::class.java)
        return entity?.toDomain(mapper)
    }

    /**
     * The most recently created profiles, newest first, at most [limit] of them.
     *
     * Bounded and ordered newest-first because the only caller is a picker that shows what was worked
     * on last; an unbounded `findAll` would grow the response for every run ever recorded while a
     * reader could only ever use the top of it.
     */
    fun findRecent(limit: Int): List<SkillProfile> =
        template
            .findAll(SkillProfileEntity::class.java, Sort.by(Sort.Direction.DESC, "createdAt"))
            .take(limit)
            .map { it.toDomain(mapper) }

    private fun SkillProfile.toEntity(): SkillProfileEntity =
        SkillProfileEntity(
            id = id,
            createdAt = createdAt,
            goalType = goal.type.name,
            goalLabel = goal.label,
            goalTargetSkillIds = goal.targetSkillIds.joinToString(","),
            goalMinutesPerDay = goal.minutesPerDay,
            skillsJson = writeSkills(skills),
        )

    private fun SkillProfileEntity.toDomain(mapper: JsonMapper): SkillProfile {
        val targets =
            goalTargetSkillIds
                .split(',')
                .filter { it.isNotBlank() }
                .map { it.trim().toInt() }
        return SkillProfile(
            id = id,
            createdAt = createdAt,
            goal =
                LearningGoal(
                    type = GoalType.valueOf(goalType),
                    label = goalLabel,
                    targetSkillIds = targets,
                    minutesPerDay = goalMinutesPerDay,
                ),
            skills = readSkills(skillsJson),
        )
    }

    private fun writeSkills(skills: List<SkillAssessment>): String =
        try {
            mapper.writeValueAsString(skills.map { SkillRecord(it.skillId, it.level, it.years) })
        } catch (e: JacksonException) {
            error("unable to serialize assessed skills: ${e.message}")
        }

    private fun readSkills(json: String): List<SkillAssessment> {
        val records: List<SkillRecord> =
            try {
                mapper.readValue(json, object : TypeReference<List<SkillRecord>>() {})
            } catch (e: JacksonException) {
                error("unable to read stored assessed skills: ${e.message}")
            }
        return records.map { SkillAssessment(skillId = it.skillId, level = it.level, years = it.years) }
    }
}

private data class SkillRecord(
    val skillId: Int,
    val level: Int,
    val years: Double,
)
