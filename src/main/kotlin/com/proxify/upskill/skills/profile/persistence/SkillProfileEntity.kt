package com.proxify.upskill.skills.profile.persistence

import org.springframework.data.annotation.Id
import org.springframework.data.relational.core.mapping.Column
import org.springframework.data.relational.core.mapping.Table
import java.time.Instant
import java.util.UUID

/**
 * Persistence row for a skill profile, kept deliberately separate from the domain type.
 *
 * The whole aggregate lives in one row: the goal's target ids as a CSV column and the assessed
 * skills as a JSON column. Profiles are always loaded whole, so child tables would only add joins
 * we could never avoid.
 */
@Table("skill_profiles")
data class SkillProfileEntity(
    @Id
    @Column("id")
    val id: UUID,
    @Column("created_at")
    val createdAt: Instant,
    @Column("goal_type")
    val goalType: String,
    @Column("goal_label")
    val goalLabel: String,
    @Column("goal_target_skill_ids")
    val goalTargetSkillIds: String,
    @Column("goal_minutes_per_day")
    val goalMinutesPerDay: Int,
    @Column("skills_json")
    val skillsJson: String,
)
