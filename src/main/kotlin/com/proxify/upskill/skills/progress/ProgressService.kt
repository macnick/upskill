package com.proxify.upskill.skills.progress

import com.proxify.upskill.skills.catalog.StepCatalog
import com.proxify.upskill.skills.path.PathService
import com.proxify.upskill.skills.path.PathVersionConflictException
import com.proxify.upskill.skills.path.StepStatus
import com.proxify.upskill.skills.path.StoredPath
import com.proxify.upskill.skills.path.persistence.PathRepository
import org.springframework.stereotype.Service
import java.util.UUID

/**
 * Marks path steps done and reports how far through a path a profile is.
 *
 * A step status is the only part of a stored path that changes after generation, so this service
 * writes through [PathRepository] while reading through [PathService]: generating stays the single
 * place a path is created or replaced, and progress only ever moves a step from TODO to DONE.
 *
 * [report] reads nothing but its argument and the catalog - no repository, no clock - so the ordering
 * and arithmetic rules unit-test directly, the way the gap analysis does.
 *
 * Completion is gated on prerequisites *inside the path*. A prerequisite the path does not contain -
 * because the learner was cleared of it, or the goal never asked for it - was satisfied when the path
 * was planned, exactly as the planner assumes in Decision D10. Demanding such a prerequisite be DONE
 * would stall progress on something the learner cannot act on, and the arithmetic of that is not
 * hypothetical: in a Python developer's 29-step path, seven steps sit behind prerequisites that are
 * not in the path - five behind steps they were cleared of and two behind steps the goal never asked
 * for. Strict checking would make 100% unreachable.
 */
@Service
class ProgressService(
    private val pathService: PathService,
    private val catalog: StepCatalog,
    private val repository: PathRepository,
) {
    /**
     * Marks [stepId] DONE and returns the path as it stands afterwards.
     *
     * Idempotent: a step that is already DONE comes back without a write, so a client retrying a lost
     * response gets the same result instead of a second completion.
     *
     * The write is compare-and-swap on the row version (Decision D22): if another request changed the
     * path between reading it here and writing it back, this one would have silently undone that
     * change, so it reloads the path and marks it once more instead - safe precisely because marking
     * a step done twice is harmless, the same reason a client retry is. A second conflict is not
     * retried further and surfaces as [PathVersionConflictException].
     *
     * @throws com.proxify.upskill.skills.path.PathNotFoundException if the profile has no path yet
     * @throws StepNotFoundException if the step is not scheduled in this profile's path
     * @throws PrerequisitesIncompleteException if a step earlier in the path is still TODO
     * @throws com.proxify.upskill.skills.path.PathVersionConflictException if the path keeps changing
     *   underneath this request
     */
    fun complete(
        profileId: UUID,
        stepId: String,
    ): StoredPath = completeAttempt(profileId, stepId, retried = false)

    private fun completeAttempt(
        profileId: UUID,
        stepId: String,
        retried: Boolean,
    ): StoredPath {
        val path = pathService.get(profileId)
        val updated = withStepDone(path, stepId) ?: return path

        return try {
            repository.update(updated)
        } catch (conflict: PathVersionConflictException) {
            if (retried) throw conflict
            completeAttempt(profileId, stepId, retried = true)
        }
    }

    /**
     * [path] with [stepId] DONE, or null when it already was and nothing needs writing.
     *
     * @throws StepNotFoundException if the step is not scheduled on [path]
     * @throws PrerequisitesIncompleteException if an in-path prerequisite is still TODO
     */
    private fun withStepDone(
        path: StoredPath,
        stepId: String,
    ): StoredPath? {
        val step = path.steps.firstOrNull { it.stepId == stepId } ?: throw StepNotFoundException(path.profileId, stepId)
        if (step.status == StepStatus.DONE) {
            return null
        }

        val pending = blockingPrerequisites(path, stepId)
        if (pending.isNotEmpty()) {
            throw PrerequisitesIncompleteException(path.profileId, stepId, pending)
        }
        return path.markDone(stepId)
    }

    /** Progress for [profileId], derived from the stored statuses on every call. */
    fun report(profileId: UUID): ProgressReport = report(pathService.get(profileId))

    /**
     * Derives a report from [path]: counts and minutes from the statuses, next step and blockers from
     * the statuses plus the catalog prerequisites.
     */
    fun report(path: StoredPath): ProgressReport {
        val done = doneIds(path)
        val minutes = minutesOf(path, done)
        val todos = path.steps.filter { it.status == StepStatus.TODO }
        val blockers = todos.associate { it.stepId to blockersOf(it.stepId, path, done) }

        return ProgressReport(
            doneCount = done.size,
            totalCount = path.steps.size,
            percent = percent(done.size, path.steps.size),
            minutesDone = minutes.first,
            minutesRemaining = minutes.second,
            nextStep = todos.firstOrNull { blockers.getValue(it.stepId).isEmpty() }?.stepId,
            blockedSteps =
                todos.mapNotNull { todo ->
                    blockers.getValue(todo.stepId).takeIf { it.isNotEmpty() }?.let { BlockedStep(todo.stepId, it) }
                },
            complete = todos.isEmpty(),
        )
    }

    /** The in-path prerequisites of [stepId] that are not DONE, in catalog order. */
    fun blockingPrerequisites(
        path: StoredPath,
        stepId: String,
    ): List<String> = blockersOf(stepId, path, doneIds(path))

    private fun blockersOf(
        stepId: String,
        path: StoredPath,
        done: Set<String>,
    ): List<String> {
        val scheduled = path.steps.map { it.stepId }.toSet()
        return prerequisitesOf(stepId).filter { it in scheduled && it !in done }
    }

    /** Minutes finished and minutes left, from the catalog estimate for each step. */
    private fun minutesOf(
        path: StoredPath,
        done: Set<String>,
    ): Pair<Int, Int> {
        var doneMinutes = 0
        var remainingMinutes = 0
        path.steps.forEach { step ->
            val minutes = catalog.byId(step.stepId)?.estMinutes ?: 0
            if (step.stepId in done) doneMinutes += minutes else remainingMinutes += minutes
        }
        return doneMinutes to remainingMinutes
    }

    /**
     * Whole percent complete, rounded down. Floor rather than round-half-up because a report must not
     * show 100% while it still lists steps to do; [ProgressReport.complete] is the only finished flag.
     */
    private fun percent(
        doneCount: Int,
        totalCount: Int,
    ): Int = if (totalCount == 0) FULL_PERCENT else doneCount * FULL_PERCENT / totalCount

    private fun prerequisitesOf(stepId: String): List<String> = catalog.byId(stepId)?.prerequisites ?: emptyList()

    private fun doneIds(path: StoredPath): Set<String> {
        val completed = path.steps.filter { it.status == StepStatus.DONE }
        return completed.map { it.stepId }.toSet()
    }

    private companion object {
        const val FULL_PERCENT = 100
    }
}

/**
 * A copy of [this] with [stepId] DONE.
 *
 * Replacing the whole path rather than patching a row is what the JSON-column storage of Decision D11
 * gives us: a path is read whole, is small, and is written whole, so a status change is one
 * versioned `UPDATE` of the single row (Decision D22).
 */
private fun StoredPath.markDone(stepId: String): StoredPath =
    copy(steps = steps.map { step -> if (step.stepId == stepId) step.copy(status = StepStatus.DONE) else step })
