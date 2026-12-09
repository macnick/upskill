package com.proxify.upskill.skills.progress

/**
 * A TODO step that cannot be started yet, and the steps of the same path holding it back.
 *
 * Only scheduled steps appear in [blockedBy]: a prerequisite the path does not contain was already
 * satisfied when the path was planned (Decision D12), so it never blocks anything.
 */
data class BlockedStep(
    val stepId: String,
    val blockedBy: List<String>,
) {
    init {
        require(blockedBy.isNotEmpty()) { "Blocked step '$stepId' needs at least one blocking step" }
        require(stepId !in blockedBy) { "Step '$stepId' cannot be blocked by itself" }
    }
}

/**
 * How far through a learning path a profile is.
 *
 * Every field is derived from the stored step statuses plus the catalog, never stored, so a report
 * cannot disagree with the path it was computed from.
 *
 * [nextStep] is the step to suggest right now, or null when nothing should be suggested. [complete]
 * says which kind of "nothing" it is: `true` means every step in the path is DONE; `false` together
 * with a null [nextStep] means steps remain but none is reachable, i.e. progress has deadlocked.
 * That cannot happen for a path the planner produced - the prerequisite graph is acyclic - so a UI
 * can treat [blockedSteps] as the explanation rather than carrying a second control flow.
 */
data class ProgressReport(
    val doneCount: Int,
    val totalCount: Int,
    val percent: Int,
    val minutesDone: Int,
    val minutesRemaining: Int,
    val nextStep: String?,
    val blockedSteps: List<BlockedStep>,
    val complete: Boolean,
) {
    init {
        require(doneCount in 0..totalCount) { "doneCount $doneCount is outside 0..$totalCount" }
        require(percent in 0..MAX_PERCENT) { "percent $percent is outside 0..$MAX_PERCENT" }
        require(minutesDone >= 0 && minutesRemaining >= 0) {
            "Minute totals must not be negative (done=$minutesDone, remaining=$minutesRemaining)"
        }
        require(complete == (doneCount == totalCount)) { "complete must mean every scheduled step is DONE" }
        require(nextStep == null || !complete) { "A complete path cannot have a next step" }
    }

    companion object {
        /** [percent] is a whole percentage, so 100 is its ceiling and the point [complete] confirms. */
        const val MAX_PERCENT = 100
    }
}
