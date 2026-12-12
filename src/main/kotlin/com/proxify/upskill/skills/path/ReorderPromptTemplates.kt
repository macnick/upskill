package com.proxify.upskill.skills.path

/**
 * The text used to ask a model about one proposed move.
 *
 * Same shape as [PromptTemplates] and for the same reasons: the system message carries the role and
 * the exact reply contract, the user message carries the data, and JSON is demanded by name, because
 * a paragraph about a move is worthless to the caller that has to act on it.
 *
 * The question is deliberately narrower than "is this order good". The rules have already established
 * that the move breaks no requirement; what they cannot tell is whether it is a *good idea* - whether
 * it fights the way the topics build on one another, or delays something the learner needs early for
 * the goal they stated. That is the only part worth spending a request on, and the prompt says so
 * explicitly: a model invited to re-check prerequisites answers a question that has already been
 * settled, and refuses moves for reasons the code has already ruled out.
 *
 * Both the current and the proposed order are shown, because "should `spring-boot-testing` move from
 * 18 to 4" means nothing without seeing what it would jump over.
 */
internal object ReorderPromptTemplates {
    /** Role, the scope of the question, and the exact reply shape. */
    val SYSTEM: String =
        """
        You are an experienced technical coach. A developer follows an ordered learning path and
        proposes to move one step to a different position. The path already respects every step's
        prerequisites, and a validator has confirmed this move breaks none, so you are NOT being
        asked to check prerequisites.

        Judge only whether the move is good for learning:
        - does it fight the way the topics build on one another?
        - does it delay something the developer needs early for their stated goal?
        - does it unblock other steps sooner, or otherwise improve the flow?

        Finished steps cannot move; they are shown for context only. Be decisive and say why.
        Reply with a single JSON object and nothing else, exactly in this shape:

        {"verdict":"ACCEPT" or "REJECT","explanation":"one or two sentences addressed to the developer"}
        """.trimIndent()

    /** The learner's goal, the proposed move, and the path before and after it. */
    fun userMessage(question: MoveQuestion): String =
        buildString {
            appendLine("## LEARNER GOAL")
            appendLine(question.goalLine)
            appendLine()
            appendLine("## CURRENT ORDER")
            appendAll(question.currentOrder)
            appendLine()
            appendLine("## PROPOSED MOVE")
            appendLine(moveLine(question))
            appendLine()
            appendLine("## ORDER AFTER THE MOVE")
            appendAll(question.proposedOrder)
            appendLine()
            append("Should the developer make this move?")
        }

    /**
     * The second and final call's user message: the original ask plus everything wrong with the first
     * answer, worded as the planner words it so either exchange reads in one voice.
     */
    fun correction(
        originalUserMessage: String,
        problems: List<String>,
    ): String = PromptTemplates.correction(originalUserMessage, problems)

    private fun moveLine(question: MoveQuestion): String =
        "Take ${question.stepId} from position ${question.fromPosition} and place it at position ${question.newPosition}."

    private fun StringBuilder.appendAll(lines: List<String>) {
        lines.forEach { appendLine(it) }
    }
}

/**
 * Everything the prompt needs, already resolved to lines of text.
 *
 * The templates object composes text and nothing else, which keeps it trivially testable and free of
 * the catalog; resolving ids to titles and statuses is [ReorderQuestionBuilder]'s job.
 */
internal data class MoveQuestion(
    val goalLine: String,
    val currentOrder: List<String>,
    val stepId: String,
    val fromPosition: Int,
    val newPosition: Int,
    val proposedOrder: List<String>,
)
