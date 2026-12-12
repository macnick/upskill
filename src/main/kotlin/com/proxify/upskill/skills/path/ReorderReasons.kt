package com.proxify.upskill.skills.path

/**
 * Every sentence the rules say about a proposed move.
 *
 * The rules are worth reading only if the learner can tell *why* something was refused, and each of
 * these messages carries the specific facts that made it so: which finished step would have to move,
 * how many positions the path actually has, which requirement would land behind which step. A generic
 * "invalid position" would leave the learner to guess the rule; these messages teach it, which is why
 * they are written with care and kept in one place where their wording can be read as a set.
 */
internal object ReorderReasons {
    /** How the rules describe a move they never had to ask anyone about. */
    const val RULES_ACCEPT: String =
        "The move keeps every requirement ahead of the step that needs it, so the rules accept it."

    /** Why the rules, and not a model, settled this. Prefixes the reply the learner sees. */
    const val RULES_DECIDED: String = "The rules decided this move; no model was consulted. "

    fun outsidePath(
        size: Int,
        newPosition: Int,
    ): String = "Position $newPosition is outside the path. It has $size steps, numbered 0 to ${size - 1}."

    fun alreadyDone(stepId: String): String = "$stepId is already done, so its position in the path is fixed."

    fun alreadyThere(
        stepId: String,
        from: Int,
    ): String = "$stepId is already at position $from, so the path would not change."

    fun crossingFinished(
        finishedStepIds: List<String>,
        newPosition: Int,
    ): String {
        val verb = if (finishedStepIds.size == 1) "is" else "are"
        return "Position $newPosition is on the other side of ${finishedStepIds.joinToString()}, which $verb " +
            "already done. A finished step keeps its position, so a step can only move between the finished ones."
    }

    fun brokenPrerequisites(blockers: List<BlockingRequirement>): String =
        blockers.joinToString(" ", prefix = "The move would break a prerequisite. ") { blocker ->
            val (stepId, prerequisiteId, prerequisitePosition, stepPosition) = blocker
            "$stepId needs $prerequisiteId first, but the requirement would sit at position $prerequisitePosition " +
                "and $stepId at position $stepPosition."
        }
}
