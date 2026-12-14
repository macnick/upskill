package com.proxify.upskill.skills.path.persistence

import com.proxify.upskill.skills.path.PathSource
import com.proxify.upskill.skills.path.PathVersionConflictException
import com.proxify.upskill.skills.path.ScheduledStep
import com.proxify.upskill.skills.path.SkippedStep
import com.proxify.upskill.skills.path.StepOrigin
import com.proxify.upskill.skills.path.StepStatus
import com.proxify.upskill.skills.path.StoredPath
import org.springframework.dao.OptimisticLockingFailureException
import org.springframework.data.jdbc.core.JdbcAggregateTemplate
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional
import tools.jackson.core.JacksonException
import tools.jackson.core.type.TypeReference
import tools.jackson.databind.json.JsonMapper
import java.util.UUID

/**
 * Stores at most one learning path per profile, as a single row.
 *
 * A path is always read whole and never queried by step, so the step list lives in a JSON column
 * beside the totals - the same shape as the profile row (Decision D7), with the same consequence:
 * individual steps cannot be selected in SQL. Marking progress one step at a time will want that,
 * and that is the moment the JSON column becomes a child table.
 */
@Repository
class PathRepository(
    private val template: JdbcAggregateTemplate,
    private val mapper: JsonMapper,
) {
    /**
     * Replaces any path already stored for this profile, as one transaction.
     *
     * Delete-then-insert rather than `save`: the caller assigns the id, so Spring Data cannot tell a
     * new aggregate from an existing one (the trap recorded in D7), and a re-plan discards the old
     * row anyway. Both statements share a transaction because without one the pair is not a
     * replacement but a destruction followed by an attempt: an insert that fails - a value too long
     * for a column, a connection lost between the statements - would leave the profile with no path
     * at all, and any reader landing between the two statements would see a 404 for a path that
     * exists on both sides of the write.
     *
     * Returns the path as stored, [StoredPath.version][com.proxify.upskill.skills.path.StoredPath.version]
     * included, so the caller holds the token the row actually carries.
     */
    @Transactional
    fun save(path: StoredPath): StoredPath {
        template.deleteById(path.profileId, SkillPathEntity::class.java)
        return template.insert(path.toEntity(mapper)).toDomain(mapper)
    }

    fun findById(profileId: UUID): StoredPath? {
        val entity = template.findById(profileId, SkillPathEntity::class.java)
        return entity?.toDomain(mapper)
    }

    /**
     * Overwrites the stored row of [path] with a single `UPDATE` instead of delete-then-insert.
     *
     * Used by every change to a path that already exists - progress, re-planning, re-ordering -
     * because the step list lives in a column of this same row: the new statuses, order, pace and
     * note all land together and no completed step is ever momentarily absent from the table.
     *
     * The write is a compare-and-swap on [StoredPath.version][com.proxify.upskill.skills.path.StoredPath.version]:
     * the `UPDATE` carries `WHERE "version" = ?` and stores the next version, so a change made by
     * another request between reading [path] and writing it back fails instead of silently undoing
     * that change. Wrapping read-modify-write in a transaction alone would not do this - at the
     * isolation H2 runs at, two transactions reading the same path both commit, and the second
     * simply overwrites the first. The framework's
     * [OptimisticLockingFailureException][org.springframework.dao.OptimisticLockingFailureException]
     * is translated into [PathVersionConflictException] so callers deal with a domain failure and
     * not a persistence one.
     *
     * Returns the path as stored, with the version the row now carries.
     *
     * @throws PathVersionConflictException if the row was changed (or deleted) since [path] was
     *   read, or was never stored
     */
    fun update(path: StoredPath): StoredPath =
        try {
            template.update(path.toEntity(mapper)).toDomain(mapper)
        } catch (conflict: OptimisticLockingFailureException) {
            throw PathVersionConflictException(path.profileId, conflict)
        }
}

/**
 * Wire shape of a scheduled step: only what is specific to this learner's path.
 *
 * [origin] defaults to [StepOrigin.RULES] so rows written before the origin existed still read
 * back - they were all produced by the deterministic planner.
 */
private data class ScheduledStepRecord(
    val stepId: String,
    val why: String,
    val status: String,
    val origin: String = StepOrigin.RULES.name,
)

private data class SkippedRecord(
    val stepId: String,
    val reason: String,
)

private val STEPS_TYPE: TypeReference<List<ScheduledStepRecord>> =
    object : TypeReference<List<ScheduledStepRecord>>() {}

private val SKIPPED_TYPE: TypeReference<List<SkippedRecord>> = object : TypeReference<List<SkippedRecord>>() {}

/** A status or origin the enum does not know is corrupt data, not a value to guess at. */
private fun scheduledStepOf(record: ScheduledStepRecord): ScheduledStep =
    ScheduledStep(
        stepId = record.stepId,
        why = record.why,
        status = StepStatus.valueOf(record.status),
        origin = StepOrigin.valueOf(record.origin),
    )

private fun stepRecordOf(step: ScheduledStep): ScheduledStepRecord =
    ScheduledStepRecord(
        stepId = step.stepId,
        why = step.why,
        status = step.status.name,
        origin = step.origin.name,
    )

internal fun SkillPathEntity.toDomain(mapper: JsonMapper): StoredPath {
    val stepRecords: List<ScheduledStepRecord> = decode(mapper, stepsJson, STEPS_TYPE, "steps")
    val skippedRecords: List<SkippedRecord> = decode(mapper, skippedJson, SKIPPED_TYPE, "skipped")
    return StoredPath(
        profileId = profileId,
        createdAt = createdAt,
        source = PathSource.valueOf(source),
        totalMinutes = totalMinutes,
        estimatedDays = estimatedDays,
        minutesPerDay = minutesPerDay,
        replanNote = replanNote,
        notice = notice,
        steps = stepRecords.map(::scheduledStepOf),
        skipped = skippedRecords.map { SkippedStep(it.stepId, it.reason) },
        version = version,
    )
}

internal fun StoredPath.toEntity(mapper: JsonMapper): SkillPathEntity =
    SkillPathEntity(
        profileId = profileId,
        createdAt = createdAt,
        source = source.name,
        totalMinutes = totalMinutes,
        estimatedDays = estimatedDays,
        minutesPerDay = minutesPerDay,
        replanNote = replanNote,
        notice = notice,
        stepsJson = encode(mapper, steps.map(::stepRecordOf), "steps"),
        skippedJson = encode(mapper, skipped.map { SkippedRecord(it.stepId, it.reason) }, "skipped"),
        version = version,
    )

/** A row we cannot read is a server fault rather than a client error, so Jackson failures are 500s. */
private fun <T> decode(
    mapper: JsonMapper,
    json: String,
    type: TypeReference<T>,
    what: String,
): T =
    try {
        mapper.readValue(json, type)
    } catch (e: JacksonException) {
        error("unable to read stored $what: ${e.message}")
    }

private fun encode(
    mapper: JsonMapper,
    value: Any,
    what: String,
): String =
    try {
        mapper.writeValueAsString(value)
    } catch (e: JacksonException) {
        error("unable to serialize $what: ${e.message}")
    }
