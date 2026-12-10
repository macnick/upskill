package com.proxify.upskill.skills.progress

import com.proxify.upskill.skills.catalog.StepCatalog
import com.proxify.upskill.skills.path.ScheduledStep
import com.proxify.upskill.skills.path.StepStatus
import com.proxify.upskill.skills.path.StoredPath
import com.proxify.upskill.skills.path.daysNeeded
import org.springframework.stereotype.Component

/**
 * Re-schedules a stored path after a learner falls behind or changes how much time they have.
 *
 * [replan] is pure - it reads only its arguments and the catalog's minute estimates, and returns a new
 * [StoredPath] instead of mutating the one it was given - so the rules below can be tested without a
 * database, the way the gap analysis and the planner are.
 *
 * Three rules, and only three:
 *
 * 1. **Completed work is sacred.** DONE steps keep their status *and their position*, so the history a
 *    learner built stays readable where it was earned. Only TODO steps move.
 * 2. **The day estimate covers what is left.** `estimatedDays` becomes the remaining TODO minutes at the
 *    effective pace, which is what "how long until I'm finished" means once part of the path is behind
 *    you. [StoredPath.totalMinutes] still describes the whole scheduled path.
 * 3. **Missing days buy a win, not a guilt trip.** When [missedDays] is positive, the shortest step that
 *    can be started right now moves to the front of the TODO run so the next sitting ends with
 *    something finished. Nothing else is reordered: the catalog's progression is a better teacher than
 *    any cleverer sequence, and the step that moved had nothing left to wait for, so prerequisites
 *    still hold.
 *
 * A prerequisite counts as satisfied when it is DONE or when the path does not contain it at all. That
 * is the rule Decision D12 established for progress and measured there - seven of the 29 steps in a
 * Python developer's path sit behind prerequisites that are not in the path - so a stricter reading
 * would sometimes leave a re-plan with no step it is allowed to choose.
 */
@Component
class Replanner(
    private val catalog: StepCatalog,
) {
    /**
     * Returns [path] re-planned after [missedDays] missed days at [newMinutesPerDay] minutes a day.
     *
     * A null [newMinutesPerDay] keeps the pace the path already has. The path carries its own pace
     * precisely so a re-plan can change it without editing the profile: a learner may study differently
     * now than they said they could when they set the goal.
     */
    fun replan(
        path: StoredPath,
        missedDays: Int,
        newMinutesPerDay: Int?,
    ): StoredPath {
        val pace = newMinutesPerDay ?: path.minutesPerDay
        val todo = path.steps.filter { it.status == StepStatus.TODO }
        val rhythmStepId = shortestStartable(todo, path).takeIf { missedDays > 0 }
        val reordered = pullToFront(todo, rhythmStepId)

        return path.copy(
            steps = rebuild(path, reordered),
            minutesPerDay = pace,
            estimatedDays = daysNeeded(todo.sumOf { minutesOf(it.stepId) }, pace),
            replanNote = note(path, pace, missedDays, rhythmStepId, todo),
        )
    }

    /** The TODO steps as they should run: unchanged, or with [stepId] pulled to the front. */
    private fun pullToFront(
        todo: List<ScheduledStep>,
        stepId: String?,
    ): List<ScheduledStep> {
        if (stepId == null) return todo
        val rhythm = todo.first { it.stepId == stepId }
        return listOf(rhythm) + todo.filterNot { it.stepId == stepId }
    }

    /**
     * The shortest TODO step whose in-path prerequisites are all DONE: doable now, and short enough to
     * finish in one sitting. Null when nothing is TODO.
     *
     * Ties break on catalog position and then id, so two equally short steps never make the choice
     * depend on iteration order.
     */
    private fun shortestStartable(
        todo: List<ScheduledStep>,
        path: StoredPath,
    ): String? {
        val startable = todo.filter { blockersOf(it.stepId, path).isEmpty() }
        val byEffort = compareBy<ScheduledStep>({ minutesOf(it.stepId) }, { positionOf(it.stepId) }, { it.stepId })
        return startable.minWithOrNull(byEffort)?.stepId
    }

    /** Writes the re-ordered [todo] steps back into [path], DONE steps holding the slots they already had. */
    private fun rebuild(
        path: StoredPath,
        todo: List<ScheduledStep>,
    ): List<ScheduledStep> {
        val next = todo.iterator()
        return path.steps.map { step -> if (step.status == StepStatus.DONE) step else next.next() }
    }

    /** In-path prerequisites of [stepId] that are still TODO. */
    private fun blockersOf(
        stepId: String,
        path: StoredPath,
    ): List<String> {
        val scheduled = path.steps.mapTo(mutableSetOf()) { it.stepId }
        val done = path.steps.filter { it.status == StepStatus.DONE }.mapTo(mutableSetOf()) { it.stepId }
        return (catalog.byId(stepId)?.prerequisites ?: emptyList()).filter { it in scheduled && it !in done }
    }

    private fun minutesOf(stepId: String): Int = catalog.byId(stepId)?.estMinutes ?: 0

    /** Catalog index, used only to break ties; an unknown step sorts last rather than blowing up. */
    private fun positionOf(stepId: String): Int = catalog.steps.indexOfFirst { it.id == stepId }

    /**
     * Plain-English account of what changed, for the learner to read.
     *
     * It names the pace, the remaining work and the step now at the front - the only three things a
     * re-plan is allowed to change - and states each of them exactly. Truncated to the column ceiling
     * rather than shortened cleverly, because every part of it is derived and none of it can overflow
     * in practice.
     */
    private fun note(
        path: StoredPath,
        pace: Int,
        missedDays: Int,
        rhythmStepId: String?,
        todo: List<ScheduledStep>,
    ): String {
        val minutes = todo.sumOf { minutesOf(it.stepId) }
        val days = daysNeeded(minutes, pace)
        val previousPace = path.minutesPerDay
        val paceChange =
            if (pace == previousPace) {
                "Kept at $pace minutes a day."
            } else {
                "Pace changed from $previousPace to $pace minutes a day."
            }
        val remaining =
            "${todo.size} step${plural(todo.size)} and $minutes minutes left, about $days day${plural(days)} at" +
                " this pace."
        return "$paceChange $remaining ${rhythmSentence(missedDays, rhythmStepId)}".take(MAX_NOTE_CHARS)
    }

    private fun rhythmSentence(
        missedDays: Int,
        rhythmStepId: String?,
    ): String =
        when {
            missedDays <= 0 -> "Nothing was missed, so the order stands."
            rhythmStepId == null -> "Everything is done, so there is nothing left to reorder."
            else -> {
                val title = catalog.byId(rhythmStepId)?.title ?: rhythmStepId
                "$missedDays missed day${plural(missedDays)}: start with '$title', the shortest step " +
                    "you can begin right now."
            }
        }

    private fun plural(count: Int): String = if (count == 1) "" else "s"

    private companion object {
        /** Ceiling of the `replan_note` column; a note is a sentence, not a report. */
        const val MAX_NOTE_CHARS = 1000
    }
}
