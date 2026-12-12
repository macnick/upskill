package com.proxify.upskill.skills.path

import com.proxify.upskill.skills.llm.LlmClient
import com.proxify.upskill.skills.llm.LlmResult
import org.springframework.stereotype.Component
import java.util.UUID

/**
 * Asks the model whether one proposed move is a good idea, within the same budget the planner keeps.
 *
 * One call; if the answer cannot be read, exactly one more with the defects named; then stop. Two
 * requests per proposal, never a third - [AiPathPlanner] explains why that ceiling is worth holding,
 * and the reasoning is identical here.
 *
 * A provider that never answered is not asked again: it does not get better a second later, and the
 * retry exists for answers that can be improved by being told what was wrong with them.
 */
@Component
class ReorderConsultant(
    private val llm: LlmClient,
    private val questionBuilder: ReorderQuestionBuilder,
    private val parser: ReorderJudgementParser,
) {
    /** The model's opinion on moving [stepId] to [newPosition] in [path], or the reason none was had. */
    fun consult(
        profileId: UUID,
        path: StoredPath,
        stepId: String,
        newPosition: Int,
        orderAfterMove: List<String>,
    ): ReorderAdvice {
        val question = questionBuilder.build(profileId, path, stepId, newPosition, orderAfterMove)
        return when (val first = ask(question)) {
            is ReorderJudgement.Said -> first.asAdvice()
            is ReorderJudgement.Unreadable -> askAgain(questionBuilder.corrected(question, first.problems))
            is ReorderJudgement.Unavailable -> ReorderAdvice.ModelAbsent(first.reason)
        }
    }

    private fun askAgain(question: ReorderQuestion): ReorderAdvice =
        when (val second = ask(question)) {
            is ReorderJudgement.Said -> second.asAdvice()
            is ReorderJudgement.Unavailable -> ReorderAdvice.ModelAbsent(second.reason)
            is ReorderJudgement.Unreadable -> ReorderAdvice.Undecidable(second.problems.first())
        }

    /** One model request: ask, then read. */
    private fun ask(question: ReorderQuestion): ReorderJudgement {
        val reply = llm.complete(question.system, question.user)
        if (reply !is LlmResult.Success) {
            return ReorderJudgement.Unavailable((reply as LlmResult.Failure).reason)
        }
        return parser.parse(reply.text)
    }

    private fun ReorderJudgement.Said.asAdvice(): ReorderAdvice = ReorderAdvice.Said(verdict, explanation)
}
