package com.proxify.upskill.skills.path.persistence

import org.springframework.data.annotation.Id
import org.springframework.data.annotation.Version
import org.springframework.data.relational.core.mapping.Column
import org.springframework.data.relational.core.mapping.Table
import java.time.Instant
import java.util.UUID

/**
 * Persistence row for a profile's learning path.
 *
 * One row per profile rather than one per step: a path is always read whole, its steps are ordered
 * inside the row and never queried individually, and a re-plan replaces all of them at once. Same
 * shape and reasoning as the profile row (Decision D7), and it inherits that table's requirement
 * that `schema.sql` quote every identifier.
 */
@Table("skill_paths")
data class SkillPathEntity(
    @Id
    @Column("profile_id")
    val profileId: UUID,
    @Column("created_at")
    val createdAt: Instant,
    @Column("source")
    val source: String,
    @Column("total_minutes")
    val totalMinutes: Int,
    @Column("estimated_days")
    val estimatedDays: Int,
    @Column("minutes_per_day")
    val minutesPerDay: Int,
    @Column("replan_note")
    val replanNote: String?,
    @Column("notice")
    val notice: String?,
    @Column("steps_json")
    val stepsJson: String,
    @Column("skipped_json")
    val skippedJson: String,
    /**
     * Concurrency token owned by Spring Data: `INSERT` starts it at 1 and every `UPDATE` carries a
     * `WHERE "version" = ?` and writes `version + 1`, so a write built from a row someone else has
     * changed since fails loudly instead of overwriting them.
     */
    @Version
    @Column("version")
    val version: Long = 0,
)
