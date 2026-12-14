package com.proxify.upskill.skills.progress

import com.proxify.upskill.skills.catalog.LearningStep
import com.proxify.upskill.skills.catalog.Skill
import com.proxify.upskill.skills.catalog.SkillTaxonomy
import com.proxify.upskill.skills.catalog.StepCatalog
import com.proxify.upskill.skills.catalog.StepLevel
import com.proxify.upskill.skills.path.PathService
import com.proxify.upskill.skills.path.PathSource
import com.proxify.upskill.skills.path.PathVersionConflictException
import com.proxify.upskill.skills.path.ScheduledStep
import com.proxify.upskill.skills.path.StepStatus
import com.proxify.upskill.skills.path.StoredPath
import com.proxify.upskill.skills.path.persistence.PathRepository
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.time.Instant
import java.util.UUID

/**
 * The rules of progress: what percent means, which step is next, what blocks what, and what marking
 * a step done is allowed to do.
 *
 * Prerequisites come from the catalog, never from the path, so the fixture is a catalog holding the
 * whole curriculum plus paths that schedule a subset of it - the shape of the real thing, where a
 * learner's path is 29 of 41 steps.
 */
class ProgressServiceTest {
    private val pathService = mockk<PathService>()
    private val repository = mockk<PathRepository>()
    private val service = ProgressService(pathService, catalog, repository)

    /** A path scheduling [scheduled] in that order, with [done] marked DONE. */
    private fun path(
        scheduled: List<String>,
        done: List<String> = emptyList(),
    ): StoredPath {
        require(done.all { it in scheduled }) { "DONE steps must be scheduled on the path" }
        return StoredPath(
            profileId = PROFILE_ID,
            createdAt = CREATED_AT,
            source = PathSource.FALLBACK,
            totalMinutes = scheduled.sumOf { MINUTES.getValue(it) },
            estimatedDays = 1,
            minutesPerDay = 60,
            replanNote = null,
            steps =
                scheduled.map { stepId ->
                    val status = if (stepId in done) StepStatus.DONE else StepStatus.TODO
                    ScheduledStep(stepId, "You have no Kotlin skill at level 3 or above.", status)
                },
            skipped = emptyList(),
        )
    }

    private fun statusOf(
        path: StoredPath,
        stepId: String,
    ): StepStatus = path.steps.first { it.stepId == stepId }.status

    @Test
    fun `a fresh path has nothing done and offers the first step`() {
        val report = service.report(path(CHAIN))

        assertThat(report.doneCount).isZero()
        assertThat(report.totalCount).isEqualTo(3)
        assertThat(report.percent).isZero()
        assertThat(report.minutesDone).isZero()
        assertThat(report.minutesRemaining).isEqualTo(90)
        assertThat(report.nextStep).isEqualTo(BASICS)
        // Everything behind the first step is blocked, which is what lets a UI grey out what cannot be
        // started yet rather than showing 29 equally clickable steps.
        assertThat(report.blockedSteps).containsExactly(
            BlockedStep(SECOND, listOf(BASICS)),
            BlockedStep(THIRD, listOf(SECOND)),
        )
        assertThat(report.complete).isFalse()
    }

    @Test
    fun `nextStep is the first TODO step whose prerequisites are all done`() {
        val report = service.report(path(CHAIN, done = listOf(BASICS)))

        assertThat(report.nextStep).isEqualTo(SECOND)
        assertThat(report.blockedSteps).containsExactly(BlockedStep(THIRD, listOf(SECOND)))
    }

    @Test
    fun `a join stays blocked until its last prerequisite is done`() {
        val scheduled = listOf(BASICS, SECOND, JOIN)

        val whileSecondRemains = service.report(path(scheduled, done = listOf(BASICS)))
        val allDone = service.report(path(scheduled, done = listOf(BASICS, SECOND)))

        assertThat(whileSecondRemains.blockedSteps).containsExactly(BlockedStep(JOIN, listOf(SECOND)))
        assertThat(whileSecondRemains.nextStep).isEqualTo(SECOND)
        assertThat(allDone.blockedSteps).isEmpty()
        assertThat(allDone.nextStep).isEqualTo(JOIN)
    }

    @Test
    fun `percent rounds down so it cannot read 100 while steps remain`() {
        val one = service.report(path(THREE, done = listOf(S1)))
        val two = service.report(path(THREE, done = listOf(S1, S2)))

        // 1 of 3 is 33.3% and 2 of 3 is 66.7%; rounding to nearest would report 67%.
        assertThat(one.percent).isEqualTo(33)
        assertThat(two.percent).isEqualTo(66)
        assertThat(two.complete).isFalse()
    }

    @Test
    fun `minutes done and remaining come from the catalog estimates`() {
        val report = service.report(path(CHAIN, done = listOf(BASICS)))

        assertThat(report.minutesDone).isEqualTo(20)
        assertThat(report.minutesRemaining).isEqualTo(70)
    }

    @Test
    fun `finishing every step completes the path and leaves no next step`() {
        val report = service.report(path(CHAIN, done = CHAIN))

        assertThat(report.complete).isTrue()
        assertThat(report.percent).isEqualTo(ProgressReport.MAX_PERCENT)
        assertThat(report.nextStep).isNull()
        assertThat(report.minutesRemaining).isZero()
    }

    @Test
    fun `a path with nothing scheduled is complete without dividing by zero`() {
        val report = service.report(path(emptyList()))

        assertThat(report.complete).isTrue()
        assertThat(report.percent).isEqualTo(ProgressReport.MAX_PERCENT)
        assertThat(report.nextStep).isNull()
        assertThat(report.totalCount).isZero()
    }

    @Test
    fun `a prerequisite the learner was cleared of does not block`() {
        // THIRD needs SECOND and CLEARED in the catalog; this learner was cleared of CLEARED, so it is
        // not on their path. Demanding it DONE would hold THIRD behind a step nobody scheduled for
        // them, which is the trap Decision D12 avoids.
        val report = service.report(path(CHAIN, done = listOf(BASICS, SECOND)))

        assertThat(report.nextStep).isEqualTo(THIRD)
        assertThat(report.blockedSteps).isEmpty()
    }

    @Test
    fun `a DONE step is never listed as blocked`() {
        // B_BRANCH is done while its own prerequisite ROOT is not, so a report that looked for
        // blockers on every step instead of only TODO ones would name B_BRANCH and imply redoing it.
        // "blocked" answers "what can I start?", and finished work is not that question.
        val report = service.report(path(FORK, done = listOf(B_BRANCH)))

        assertThat(report.blockedSteps.map { it.stepId }).containsExactly(C_BRANCH, D_JOIN)
        assertThat(report.doneCount).isEqualTo(1)
        assertThat(report.nextStep).isEqualTo(ROOT)
    }

    @Test
    fun `blockedSteps are reported in path order with their own blockers`() {
        val report = service.report(path(FORK))

        assertThat(report.blockedSteps.map { it.stepId }).containsExactly(B_BRANCH, C_BRANCH, D_JOIN)
        assertThat(report.blockedSteps.first().blockedBy).containsExactly(ROOT)
        assertThat(report.blockedSteps.last().blockedBy).containsExactly(B_BRANCH, C_BRANCH)
        assertThat(report.nextStep).isEqualTo(ROOT)
    }

    @Test
    fun `completing a step saves it DONE and returns the path afterwards`() {
        val saved = slot<StoredPath>()
        every { pathService.get(PROFILE_ID) } returns path(CHAIN)
        every { repository.update(capture(saved)) } answers { firstArg() }

        val result = service.complete(PROFILE_ID, BASICS)

        assertThat(statusOf(saved.captured, BASICS)).isEqualTo(StepStatus.DONE)
        assertThat(statusOf(result, BASICS)).isEqualTo(StepStatus.DONE)
        assertThat(statusOf(result, SECOND)).isEqualTo(StepStatus.TODO)
    }

    @Test
    fun `completing an already DONE step is idempotent and writes nothing`() {
        val already = path(CHAIN, done = listOf(BASICS))
        every { pathService.get(PROFILE_ID) } returns already

        val result = service.complete(PROFILE_ID, BASICS)

        assertThat(result).isEqualTo(already)
        verify(exactly = 0) { repository.update(any()) }
    }

    @Test
    fun `completing a step whose prerequisite is TODO is refused and names it`() {
        every { pathService.get(PROFILE_ID) } returns path(CHAIN)

        assertThatThrownBy { service.complete(PROFILE_ID, THIRD) }
            .isInstanceOfSatisfying(PrerequisitesIncompleteException::class.java) { exception ->
                assertThat(exception.profileId).isEqualTo(PROFILE_ID)
                assertThat(exception.stepId).isEqualTo(THIRD)
                assertThat(exception.pendingStepIds).containsExactly(SECOND)
            }
        verify(exactly = 0) { repository.update(any()) }
    }

    @Test
    fun `completing a step that is not scheduled on the path is refused`() {
        every { pathService.get(PROFILE_ID) } returns path(CHAIN)

        assertThatThrownBy { service.complete(PROFILE_ID, JOIN) }
            .isInstanceOfSatisfying(StepNotFoundException::class.java) { exception ->
                assertThat(exception.profileId).isEqualTo(PROFILE_ID)
                assertThat(exception.stepId).isEqualTo(JOIN)
            }
        verify(exactly = 0) { repository.update(any()) }
    }

    @Test
    fun `a step whose only outstanding prerequisite was cleared can be completed`() {
        every { pathService.get(PROFILE_ID) } returns path(CHAIN, done = listOf(SECOND))
        every { repository.update(any()) } answers { firstArg() }

        val result = service.complete(PROFILE_ID, THIRD)

        assertThat(statusOf(result, THIRD)).isEqualTo(StepStatus.DONE)
    }

    @Test
    fun `a conflicting write retries once against the freshly read path`() {
        // The competing request finished S1 while this one was writing S2; both steps are
        // unblocked, so the only thing the conflict can cost is the other request's write.
        every { pathService.get(PROFILE_ID) } returnsMany listOf(path(THREE), path(THREE, done = listOf(S1)))
        val attempts = mutableListOf<StoredPath>()
        var rejections = 1
        every { repository.update(any()) } answers {
            val candidate = firstArg<StoredPath>()
            attempts += candidate
            if (rejections-- > 0) throw PathVersionConflictException(PROFILE_ID) else candidate
        }

        val result = service.complete(PROFILE_ID, S2)

        // The first write carried the stale snapshot; the retry marked S2 done on the re-read
        // path, which already had S1 done from the competing request.
        assertThat(attempts).hasSize(2)
        assertThat(statusOf(attempts[0], S1)).isEqualTo(StepStatus.TODO)
        assertThat(statusOf(attempts[1], S1)).isEqualTo(StepStatus.DONE)
        assertThat(statusOf(result, S2)).isEqualTo(StepStatus.DONE)
        verify(exactly = 2) { pathService.get(PROFILE_ID) }
    }

    @Test
    fun `a second conflict is not retried again and propagates`() {
        every { pathService.get(PROFILE_ID) } returns path(CHAIN)
        every { repository.update(any()) } throws PathVersionConflictException(PROFILE_ID)

        assertThatThrownBy { service.complete(PROFILE_ID, BASICS) }
            .isInstanceOf(PathVersionConflictException::class.java)

        verify(exactly = 2) { repository.update(any()) }
        verify(exactly = 2) { pathService.get(PROFILE_ID) }
    }

    private companion object {
        const val KOTLIN = 124
        const val BASICS = "a-basics"
        const val SECOND = "a-second"
        const val THIRD = "a-third"
        const val JOIN = "a-join"
        const val CLEARED = "a-cleared"
        const val ROOT = "a-root"
        const val B_BRANCH = "b-branch"
        const val C_BRANCH = "c-branch"
        const val D_JOIN = "d-join"
        const val S1 = "s-one"
        const val S2 = "s-two"
        const val S3 = "s-three"

        val PROFILE_ID: UUID = UUID.fromString("00000000-0000-0000-0000-000000000001")
        val CREATED_AT: Instant = Instant.parse("2025-01-01T00:00:00Z")

        val CHAIN = listOf(BASICS, SECOND, THIRD)
        val FORK = listOf(ROOT, B_BRANCH, C_BRANCH, D_JOIN)
        val THREE = listOf(S1, S2, S3)

        private val PREREQUISITES: Map<String, List<String>> =
            mapOf(
                SECOND to listOf(BASICS),
                THIRD to listOf(SECOND, CLEARED),
                JOIN to listOf(BASICS, SECOND),
                B_BRANCH to listOf(ROOT),
                C_BRANCH to listOf(ROOT),
                D_JOIN to listOf(B_BRANCH, C_BRANCH),
            )

        /** Every step the tests can name; minutes are 10-40 so the arithmetic stays readable. */
        private val MINUTES: Map<String, Int> =
            mapOf(
                BASICS to 20,
                SECOND to 30,
                THIRD to 40,
                JOIN to 40,
                CLEARED to 15,
                ROOT to 10,
                B_BRANCH to 10,
                C_BRANCH to 10,
                D_JOIN to 10,
                S1 to 10,
                S2 to 10,
                S3 to 10,
            )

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
