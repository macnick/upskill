package com.proxify.upskill.skills.path.persistence

import com.proxify.upskill.skills.path.PathSource
import com.proxify.upskill.skills.path.ScheduledStep
import com.proxify.upskill.skills.path.SkippedStep
import com.proxify.upskill.skills.path.StepStatus
import com.proxify.upskill.skills.path.StoredPath
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import java.time.Instant
import java.util.UUID

/**
 * Round-trips a stored path through H2, including step statuses.
 *
 * Status has to survive a read unchanged: progress is the one thing a path holds that cannot be
 * recomputed, so a repository that quietly reset steps to TODO would make finished work vanish.
 */
@SpringBootTest
class PathRepositoryTest(
    @Autowired private val repository: PathRepository,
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
                        ScheduledStep("a-first", "You have no Kotlin skill at level 3 or above.", StepStatus.DONE),
                        ScheduledStep("b-second", "Required next because a is done.", StepStatus.TODO),
                        ScheduledStep("c-third", "Required after b.", StepStatus.TODO),
                    ),
                skipped = listOf(SkippedStep("kotlin-collections-basics", "You rate Python 4/5.")),
            )

        repository.save(saved)

        assertThat(repository.findById(profileId)).isEqualTo(saved)
    }

    @Test
    fun `saving again replaces the path rather than adding a second one`() {
        val profileId = UUID.randomUUID()
        val first =
            StoredPath(
                profileId = profileId,
                createdAt = Instant.parse("2025-03-04T09:00:00Z"),
                source = PathSource.FALLBACK,
                totalMinutes = 45,
                estimatedDays = 1,
                minutesPerDay = 30,
                replanNote = null,
                steps = listOf(ScheduledStep("old-step", "Old reason.", StepStatus.DONE)),
                skipped = emptyList(),
            )
        val second =
            StoredPath(
                profileId = profileId,
                createdAt = Instant.parse("2025-03-04T09:00:00Z"),
                source = PathSource.FALLBACK,
                totalMinutes = 90,
                estimatedDays = 2,
                minutesPerDay = 60,
                replanNote = "Pace changed from 30 to 60 minutes a day.",
                steps =
                    listOf(
                        ScheduledStep("new-step", "New reason.", StepStatus.TODO),
                        ScheduledStep("other", "Another reason.", StepStatus.TODO),
                    ),
                skipped = emptyList(),
            )

        repository.save(first)
        repository.save(second)

        assertThat(repository.findById(profileId)).isEqualTo(second)
    }

    @Test
    fun `updating a path rewrites it in place rather than adding a second row`() {
        val profileId = UUID.randomUUID()
        repository.save(
            StoredPath(
                profileId = profileId,
                createdAt = Instant.parse("2025-03-04T09:00:00Z"),
                source = PathSource.FALLBACK,
                totalMinutes = 75,
                estimatedDays = 3,
                minutesPerDay = 30,
                replanNote = null,
                steps = listOf(ScheduledStep("only-step", "Reason.", StepStatus.TODO)),
                skipped = emptyList(),
            ),
        )

        repository.update(
            StoredPath(
                profileId = profileId,
                createdAt = Instant.parse("2025-03-04T09:00:00Z"),
                source = PathSource.FALLBACK,
                totalMinutes = 75,
                estimatedDays = 1,
                minutesPerDay = 90,
                replanNote = "Pace changed from 30 to 90 minutes a day.",
                steps = listOf(ScheduledStep("only-step", "Reason.", StepStatus.TODO)),
                skipped = emptyList(),
            ),
        )

        assertThat(repository.findById(profileId)?.minutesPerDay).isEqualTo(90)
        assertThat(repository.findById(profileId)?.replanNote).isEqualTo("Pace changed from 30 to 90 minutes a day.")
    }

    @Test
    fun `a profile with no stored path reads as null`() {
        assertThat(repository.findById(UUID.randomUUID())).isNull()
    }

    @Test
    fun `updating a path that does not exist stores nothing`() {
        val profileId = UUID.randomUUID()

        repository.update(
            StoredPath(
                profileId = profileId,
                createdAt = Instant.parse("2025-03-04T09:00:00Z"),
                source = PathSource.FALLBACK,
                totalMinutes = 30,
                estimatedDays = 1,
                minutesPerDay = 30,
                replanNote = "Note.",
                steps = listOf(ScheduledStep("ghost-step", "Reason.", StepStatus.TODO)),
                skipped = emptyList(),
            ),
        )

        assertThat(repository.findById(profileId)).isNull()
    }
}
