package com.proxify.upskill.skills.progress

import com.proxify.upskill.skills.catalog.LearningStep
import com.proxify.upskill.skills.catalog.Skill
import com.proxify.upskill.skills.catalog.SkillTaxonomy
import com.proxify.upskill.skills.catalog.StepCatalog
import com.proxify.upskill.skills.catalog.StepLevel
import com.proxify.upskill.skills.path.PathSource
import com.proxify.upskill.skills.path.ScheduledStep
import com.proxify.upskill.skills.path.StepStatus
import com.proxify.upskill.skills.path.StoredPath
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.Instant
import java.util.UUID

/**
 * The re-planning rules: completed work does not move, the day estimate follows the remaining work at
 * the effective pace, and a learner who lost days is handed the shortest step they can finish now.
 *
 * As in [ProgressServiceTest], prerequisites come from a catalog holding the whole curriculum while
 * the path schedules a subset of it, so steps can be blocked by a prerequisite the learner was cleared
 * of - the situation that makes Decision D12's in-path rule matter.
 */
class ReplannerTest {
    private val replanner = Replanner(catalog)

    /**
     * A path scheduling [scheduled] in that order, with [done] marked DONE, at [pace] minutes a day
     * and [days] as the day estimate the path was generated with.
     */
    private fun path(
        scheduled: List<String>,
        done: List<String> = emptyList(),
        pace: Int = 60,
        days: Int = 1,
        note: String? = null,
    ): StoredPath {
        require(done.all { it in scheduled }) { "DONE steps must be scheduled on the path" }
        return StoredPath(
            profileId = PROFILE_ID,
            createdAt = CREATED_AT,
            source = PathSource.FALLBACK,
            totalMinutes = scheduled.sumOf { MINUTES.getValue(it) },
            estimatedDays = days,
            minutesPerDay = pace,
            replanNote = note,
            steps =
                scheduled.map { stepId ->
                    val status = if (stepId in done) StepStatus.DONE else StepStatus.TODO
                    ScheduledStep(stepId, "You have no Kotlin skill at level 3 or above.", status)
                },
            skipped = emptyList(),
        )
    }

    private fun idsOf(path: StoredPath): List<String> = path.steps.map { it.stepId }

    @Test
    fun `DONE steps keep their status and their place`() {
        val original = path(FIVE, done = listOf(BASICS, SECOND), pace = 60, days = 5)

        val replanned = replanner.replan(original, missedDays = 3, newMinutesPerDay = 25)

        assertThat(replanned.steps.take(2)).isEqualTo(original.steps.take(2))
        assertThat(replanned.steps.filter { it.status == StepStatus.DONE }.map { it.stepId })
            .containsExactly(BASICS, SECOND)
        assertThat(replanned.steps.map { it.stepId }).containsExactlyInAnyOrderElementsOf(FIVE)
    }

    @Test
    fun `a missed day puts the shortest step the learner can start right now at the front`() {
        val original = path(FIVE, done = listOf(BASICS))

        val replanned = replanner.replan(original, missedDays = 1, newMinutesPerDay = null)

        // QUICK is 10 minutes and its only prerequisite is not in the path; SECOND is the other
        // startable step at 30, THIRD and LATE are still blocked.
        assertThat(idsOf(replanned)).containsExactly(BASICS, QUICK, SECOND, THIRD, LATE)
    }

    @Test
    fun `the step moved to the front may come from anywhere in the remaining run`() {
        val original = path(listOf(BASICS, SECOND, THIRD, QUICK, LATE))

        val replanned = replanner.replan(original, missedDays = 2, newMinutesPerDay = null)

        assertThat(idsOf(replanned)).containsExactly(QUICK, BASICS, SECOND, THIRD, LATE)
    }

    @Test
    fun `every in-path prerequisite still comes before the step that needs it`() {
        val original = path(FIVE, done = listOf(BASICS))

        val replanned = replanner.replan(original, missedDays = 5, newMinutesPerDay = 15)

        assertThat(violationsOf(replanned)).isEmpty()
    }

    /** Step ids scheduled after one of their own in-path prerequisites, which must never happen. */
    private fun violationsOf(path: StoredPath): List<String> {
        val position = path.steps.withIndex().associate { (index, step) -> step.stepId to index }
        return path.steps
            .flatMap { step -> prerequisitesOf(step.stepId).filter { it in position }.map { it to step.stepId } }
            .filter { (prerequisite, dependent) -> position.getValue(prerequisite) > position.getValue(dependent) }
            .map { (prerequisite, dependent) -> "$prerequisite after $dependent" }
    }

    @Test
    fun `the day estimate covers the remaining minutes at the new pace`() {
        // SECOND, THIRD, QUICK and LATE are left: 30 + 40 + 10 + 15 = 95 minutes.
        val original = path(FIVE, done = listOf(BASICS), pace = 60, days = 2)

        assertThat(replanner.replan(original, missedDays = 0, newMinutesPerDay = 25).estimatedDays).isEqualTo(4)
        assertThat(replanner.replan(original, missedDays = 0, newMinutesPerDay = 95).estimatedDays).isEqualTo(1)
        assertThat(replanner.replan(original, missedDays = 0, newMinutesPerDay = 96).estimatedDays).isEqualTo(1)
        assertThat(replanner.replan(original, missedDays = 0, newMinutesPerDay = 10).estimatedDays).isEqualTo(10)
    }

    @Test
    fun `omitting the new pace keeps the pace the path already had`() {
        val original = path(FIVE, done = listOf(BASICS), pace = 45)

        val replanned = replanner.replan(original, missedDays = 2, newMinutesPerDay = null)

        assertThat(replanned.minutesPerDay).isEqualTo(45)
        assertThat(replanned.replanNote).contains("Kept at 45 minutes a day")
        assertThat(replanned.replanNote).doesNotContain("changed")
    }

    @Test
    fun `a changed pace is stored and named in the note`() {
        val original = path(FIVE, done = listOf(BASICS), pace = 45)

        val replanned = replanner.replan(original, missedDays = 0, newMinutesPerDay = 90)

        assertThat(replanned.minutesPerDay).isEqualTo(90)
        assertThat(replanned.replanNote).contains("Pace changed from 45 to 90 minutes a day")
    }

    @Test
    fun `with nothing missed the order stands and the note says so`() {
        val original = path(FIVE, done = listOf(BASICS))

        val replanned = replanner.replan(original, missedDays = 0, newMinutesPerDay = null)

        assertThat(idsOf(replanned)).containsExactlyElementsOf(FIVE)
        assertThat(replanned.replanNote).contains("Nothing was missed")
    }

    @Test
    fun `the note is never blank and never longer than the column allows`() {
        val original = path(FIVE, done = listOf(BASICS), pace = 60)

        listOf(0, 1, 12, 365).forEach { missed ->
            listOf<Int?>(null, 5, 480).forEach { pace ->
                assertThat(replanner.replan(original, missed, pace).replanNote).isNotBlank()
            }
        }
        assertThat(replanner.replan(original, 365, 480).replanNote).hasSizeLessThanOrEqualTo(MAX_NOTE_CHARS)
    }

    @Test
    fun `a finished path re-plans to zero days without inventing a step`() {
        val original = path(listOf(BASICS, SECOND), done = listOf(BASICS, SECOND), pace = 30, days = 2)

        val replanned = replanner.replan(original, missedDays = 4, newMinutesPerDay = 60)

        assertThat(idsOf(replanned)).containsExactly(BASICS, SECOND)
        assertThat(replanned.estimatedDays).isZero()
        assertThat(replanned.replanNote).contains("Everything is done")
    }

    @Test
    fun `the same path and request always produce the same result`() {
        val original = path(FIVE, done = listOf(BASICS), pace = 60)

        val first = replanner.replan(original, missedDays = 3, newMinutesPerDay = 20)
        repeat(5) {
            assertThat(replanner.replan(original, missedDays = 3, newMinutesPerDay = 20)).isEqualTo(first)
        }
    }

    @Test
    fun `re-planning returns a copy and leaves the path it was given untouched`() {
        val original = path(FIVE, done = listOf(BASICS), pace = 60)
        val snapshot = original.copy()

        val replanned = replanner.replan(original, missedDays = 9, newMinutesPerDay = 480)

        assertThat(replanned).isNotSameAs(original)
        assertThat(original).isEqualTo(snapshot)
    }

    @Test
    fun `the front step is the shortest startable one, not the shortest overall`() {
        val original = path(listOf(BASICS, SECOND, QUICK, NARROW), done = listOf(BASICS))

        val replanned = replanner.replan(original, missedDays = 1, newMinutesPerDay = null)

        // NARROW is the shortest step left at 5 minutes but waits on SECOND; QUICK is 10 minutes and
        // startable, so the rhythm step has to be QUICK.
        assertThat(idsOf(replanned)).containsExactly(BASICS, QUICK, SECOND, NARROW)
        assertThat(violationsOf(replanned)).isEmpty()
    }

    @Test
    fun `equal-length startable steps tie-break on catalog order, not on path order`() {
        val original = path(listOf(BASICS, TIE_SECOND, TIE_FIRST), done = listOf(BASICS))

        val replanned = replanner.replan(original, missedDays = 1, newMinutesPerDay = null)

        // Both are 20 minutes and both are startable; the catalog lists TIE_FIRST first, so the
        // choice cannot depend on which of them the path happened to schedule first.
        assertThat(idsOf(replanned)).containsExactly(BASICS, TIE_FIRST, TIE_SECOND)
    }

    private fun prerequisitesOf(stepId: String): List<String> = catalog.byId(stepId)?.prerequisites ?: emptyList()

    private companion object {
        const val KOTLIN = 124
        const val MAX_NOTE_CHARS = 1000
        const val BASICS = "a-basics"
        const val SECOND = "a-second"
        const val THIRD = "a-third"
        const val QUICK = "x-quick"
        const val LATE = "x-late"
        const val NARROW = "x-narrow"
        const val TIE_FIRST = "x-tie-first"
        const val TIE_SECOND = "x-tie-second"
        const val CLEARED = "a-cleared"
        const val ROOT = "a-root"
        const val BRANCH = "a-branch"

        /** A path with one completed step, two blocked steps and one 10-minute step startable now. */
        val FIVE = listOf(BASICS, SECOND, THIRD, QUICK, LATE)

        val PROFILE_ID: UUID = UUID.fromString("00000000-0000-0000-0000-000000000002")
        val CREATED_AT: Instant = Instant.parse("2025-01-01T00:00:00Z")

        private val PREREQUISITES: Map<String, List<String>> =
            mapOf(
                SECOND to listOf(BASICS),
                THIRD to listOf(SECOND, CLEARED),
                QUICK to listOf(CLEARED),
                LATE to listOf(QUICK),
                NARROW to listOf(SECOND),
                TIE_SECOND to listOf(SECOND),
                BRANCH to listOf(ROOT),
            )

        private val MINUTES: Map<String, Int> =
            mapOf(
                BASICS to 20,
                SECOND to 30,
                THIRD to 40,
                QUICK to 10,
                LATE to 15,
                NARROW to 5,
                TIE_FIRST to 20,
                TIE_SECOND to 20,
                CLEARED to 15,
                ROOT to 10,
                BRANCH to 10,
            )

        /** TIE_FIRST precedes TIE_SECOND here, which is what makes it win an equal-minutes tie. */
        val catalog: StepCatalog =
            StepCatalog.of(
                MINUTES.keys.map { stepId ->
                    LearningStep(
                        id = stepId,
                        title = "Title of $stepId",
                        targetSkillId = KOTLIN,
                        level = StepLevel.BEGINNER,
                        estMinutes = MINUTES.getValue(stepId),
                        prerequisites = PREREQUISITES[stepId].orEmpty(),
                    )
                },
                SkillTaxonomy.of(listOf(Skill(id = KOTLIN, name = "Kotlin", parentId = null))),
            )
    }
}
