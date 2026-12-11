package com.proxify.upskill.skills.path.persistence

import com.proxify.upskill.skills.path.PathSource
import com.proxify.upskill.skills.path.ScheduledStep
import com.proxify.upskill.skills.path.SkippedStep
import com.proxify.upskill.skills.path.StepOrigin
import com.proxify.upskill.skills.path.StepStatus
import com.proxify.upskill.skills.path.StoredPath
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.jdbc.core.JdbcTemplate
import java.sql.Timestamp
import java.time.Instant
import java.util.UUID

/** The reason the gap analysis produces for a step nothing covers. */
private const val NO_KOTLIN = "You have no Kotlin skill at level 3 or above."

/**
 * Round-trips a stored path through H2, including step statuses.
 *
 * Status has to survive a read unchanged: progress is the one thing a path holds that cannot be
 * recomputed, so a repository that quietly reset steps to TODO would make finished work vanish. The
 * per-step origin and the generation notice ride in the same row and are asserted on the same trip.
 */
@SpringBootTest
class PathRepositoryTest(
    @Autowired private val repository: PathRepository,
    @Autowired private val jdbc: JdbcTemplate,
) {
    @Test
    fun `a saved path reads back with its step order and statuses intact`() {
        val profileId = UUID.randomUUID()
        val saved =
            StoredPath(
                profileId = profileId,
                createdAt = Instant.parse("2025-03-04T09:00:00Z"),
                source = PathSource.FALLBACK,
                totalMinutes = 130,
                estimatedDays = 3,
                minutesPerDay = 45,
                replanNote = null,
                steps =
                    listOf(
                        ScheduledStep(
                            stepId = "a-first",
                            why = NO_KOTLIN,
                            status = StepStatus.DONE,
                            origin = StepOrigin.AI,
                        ),
                        ScheduledStep(
                            stepId = "b-second",
                            why = "Required next because a is done.",
                            status = StepStatus.TODO,
                            origin = StepOrigin.ADDED,
                        ),
                        ScheduledStep(
                            stepId = "c-third",
                            why = "Required after b.",
                            status = StepStatus.TODO,
                            origin = StepOrigin.RULES,
                        ),
                    ),
                notice = "1 step the AI left out was added automatically",
                skipped = listOf(SkippedStep("kotlin-collections-basics", "You rate Python 4/5")),
            )

        repository.save(saved)

        assertThat(repository.findById(profileId)).isEqualTo(saved)
    }

    @Test
    fun `saving again replaces the path rather than adding a second one`() {
        val profileId = UUID.randomUUID()
        val first = pathWith(profileId, steps = listOf(ScheduledStep("old-step", "Old reason.", StepStatus.DONE)))
        val second =
            pathWith(
                profileId,
                replanNote = "Pace changed from 30 to 60 minutes a day.",
                minutesPerDay = 60,
                steps =
                    listOf(
                        ScheduledStep("new-step", "New reason.", StepStatus.TODO),
                        ScheduledStep("other", "Another reason.", StepStatus.TODO),
                    ),
            )

        repository.save(first)
        repository.save(second)

        assertThat(repository.findById(profileId)).isEqualTo(second)
    }

    @Test
    fun `updating a path rewrites it in place rather than adding a second row`() {
        val profileId = UUID.randomUUID()
        val steps = listOf(ScheduledStep("only-step", "Reason.", StepStatus.TODO))
        repository.save(pathWith(profileId, steps = steps))

        val replanned =
            pathWith(
                profileId,
                replanNote = "Pace changed from 30 to 90 minutes a day.",
                minutesPerDay = 90,
                steps = steps,
            )

        repository.update(replanned)

        assertThat(repository.findById(profileId)?.minutesPerDay).isEqualTo(90)
        assertThat(repository.findById(profileId)?.replanNote).isEqualTo("Pace changed from 30 to 90 minutes a day.")
    }

    /**
     * Reads a row written before steps carried an origin.
     *
     * Inserted as raw JSON rather than through the repository, because the repository always writes
     * the field: the only way to exercise an old row is to write one the way the old code did. Every
     * such path came from the deterministic planner, so a missing `origin` means
     * [StepOrigin.RULES] and an existing database needs no migration.
     */
    @Test
    fun `a stored step with no origin reads back as a rule-based one`() {
        val profileId = UUID.randomUUID()
        jdbc.update(
            // Every identifier quoted, exactly as schema.sql declares them (Decision D7).
            """
            INSERT INTO "skill_paths" ("profile_id", "created_at", "source", "total_minutes",
                                       "estimated_days", "minutes_per_day", "replan_note", "notice",
                                       "steps_json", "skipped_json")
            VALUES (?, ?, 'FALLBACK', 30, 1, 30, NULL, NULL, ?, '[]')
            """.trimIndent(),
            profileId,
            Timestamp.from(Instant.parse("2025-03-04T09:00:00Z")),
            """[{"stepId":"a-first","why":"$NO_KOTLIN","status":"TODO"}]""",
        )

        val read = repository.findById(profileId)

        val legacyStep = ScheduledStep("a-first", NO_KOTLIN, StepStatus.TODO, StepOrigin.RULES)

        assertThat(requireNotNull(read).steps.single()).isEqualTo(legacyStep)
        assertThat(read.notice).isNull()
    }

    @Test
    fun `a profile with no stored path reads as null`() {
        assertThat(repository.findById(UUID.randomUUID())).isNull()
    }

    @Test
    fun `updating a path that does not exist stores nothing`() {
        val profileId = UUID.randomUUID()

        val ghost = listOf(ScheduledStep("ghost-step", "Reason.", StepStatus.TODO))

        repository.update(pathWith(profileId, replanNote = "Note.", steps = ghost))

        assertThat(repository.findById(profileId)).isNull()
    }

    private fun pathWith(
        profileId: UUID,
        steps: List<ScheduledStep>,
        replanNote: String? = null,
        minutesPerDay: Int = 30,
    ): StoredPath =
        StoredPath(
            profileId = profileId,
            createdAt = Instant.parse("2025-03-04T09:00:00Z"),
            source = PathSource.FALLBACK,
            totalMinutes = 30 * steps.size,
            estimatedDays = steps.size,
            minutesPerDay = minutesPerDay,
            replanNote = replanNote,
            steps = steps,
            skipped = emptyList(),
        )
}
