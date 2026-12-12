package com.proxify.upskill.skills.path

import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component
import tools.jackson.core.JacksonException
import tools.jackson.databind.DeserializationFeature
import tools.jackson.databind.json.JsonMapper
import tools.jackson.databind.node.ObjectNode

/**
 * Reads a model's reply about a proposed move into a [ReorderJudgement].
 *
 * Parse and contract check live in one class here, unlike the planner's split between [AiPlanParser]
 * and [AiPlanValidator], because there is nothing external to validate a verdict against: the rules
 * have already settled the facts of the move, and what remains is whether two keys arrived with the
 * right values. Splitting that check into a second class would only move one string to another file.
 *
 * Lenient about presentation, strict about meaning - the same bargain the planner makes. A ```json
 * fence is absorbed and an unexpected key ignored, while a missing verdict, a verdict word outside
 * ACCEPT/REJECT, or an explanation too empty to show a learner is refused with a message the model can
 * act on. Nothing is ever coerced into a verdict: a reply that names no verdict is not agreement, and
 * applying a move because a model mumbled is a move nobody chose.
 */
@Component
class ReorderJudgementParser(
    mapper: JsonMapper,
) {
    private val log = LoggerFactory.getLogger(ReorderJudgementParser::class.java)

    private val reader =
        mapper
            .readerFor(ObjectNode::class.java)
            .without(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)

    /** Reads [text] as a verdict, tolerating prose and code fences around the JSON object. */
    fun parse(text: String): ReorderJudgement {
        val json =
            AiPlanJsonExtraction.findJsonObject(text)
                ?: return ReorderJudgement.Unreadable(listOf(noJsonObjectMessage(text)))
        return readVerdict(json)
    }

    /**
     * Distinguishes "the model sent nothing" from "what it sent has no object in it".
     *
     * Both name the two keys we need, because this string is read back by the model on the retry and
     * "I found no object" gives it nothing to change.
     */
    private fun noJsonObjectMessage(text: String): String {
        val whatHappened =
            if (text.isBlank()) "The model returned no text to parse." else "No JSON object found in the model's reply."
        return "$whatHappened Reply with a JSON object holding `verdict` and `explanation`."
    }

    private fun readVerdict(json: String): ReorderJudgement =
        try {
            verdictOf(reader.readValue(json))
        } catch (failure: JacksonException) {
            unreadable(failure)
        }

    /** Reports every defect at once, so the one retry available can fix all of them. */
    private fun verdictOf(node: ObjectNode): ReorderJudgement {
        val verdict = verdictWord(node)
        val explanation =
            node
                .path(EXPLANATION_FIELD)
                .asString(null)
                ?.trim()
                .orEmpty()
        val problems = listOfNotNull(verdictProblem(verdict), explanationProblem(explanation))
        if (problems.isNotEmpty() || verdict == null) {
            return ReorderJudgement.Unreadable(problems)
        }
        return ReorderJudgement.Said(verdict, explanation)
    }

    /** The verdict, or null when the key is absent or names nothing we recognise. */
    private fun verdictWord(node: ObjectNode): ReorderVerdict? {
        val word =
            node
                .path(VERDICT_FIELD)
                .asString(null)
                ?.trim()
                ?.uppercase() ?: return null
        return ReorderVerdict.entries.firstOrNull { it.name == word }
    }

    private fun verdictProblem(verdict: ReorderVerdict?): String? = VERDICT_REQUIRED.takeIf { verdict == null }

    /** Not `ifBlank`, which hands the explanation back unchanged whenever it *is* present. */
    private fun explanationProblem(explanation: String): String? = EXPLANATION_REQUIRED.takeIf { explanation.isBlank() }

    /**
     * Explains the failure without quoting the reply.
     *
     * Jackson's own message is logged but not returned: it carries a column pointer and a fragment of
     * the document, and the document repeats the learner's step list.
     */
    private fun unreadable(failure: JacksonException): ReorderJudgement.Unreadable {
        log.warn("Could not parse reorder verdict: {}", failure.originalMessage ?: failure.javaClass.simpleName)
        return ReorderJudgement.Unreadable(
            listOf("Could not parse the model's reply because the JSON in it is not well formed."),
        )
    }

    private companion object {
        const val VERDICT_FIELD = "verdict"
        const val EXPLANATION_FIELD = "explanation"
        val VERDICT_REQUIRED = """The `verdict` field must be exactly "ACCEPT" or "REJECT" """.trimEnd()
        const val EXPLANATION_REQUIRED =
            "The `explanation` field must be one or two sentences addressed to the developer."
    }
}
