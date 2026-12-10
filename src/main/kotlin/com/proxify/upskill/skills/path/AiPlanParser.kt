package com.proxify.upskill.skills.path

import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component
import tools.jackson.core.JacksonException
import tools.jackson.core.exc.StreamReadException
import tools.jackson.databind.DeserializationFeature
import tools.jackson.databind.json.JsonMapper

/**
 * Turns model text into an [AiPlan].
 *
 * This is the boundary between prose a model wrote and data the service can act on, so it is
 * strict about shape and forgiving about presentation: surrounding prose, a ```json fence and the
 * snake_case spelling of `est_minutes` are absorbed, while anything that would force a guess about
 * *intent* - no object at all, `steps` being a string, a step that is a bare word rather than an
 * object - is rejected with a message that can be sent straight back to the model.
 *
 * It never throws. A malformed document is an ordinary outcome of calling a language model, and the
 * caller's choice between "re-prompt" and "use the deterministic planner" should not depend on
 * which Jackson subclass was raised. No catalog checks happen here either; that is
 * [AiPlanValidator], which keeps this class testable without a curriculum.
 */
@Component
class AiPlanParser(
    mapper: JsonMapper,
) {
    private val log = LoggerFactory.getLogger(AiPlanParser::class.java)

    /**
     * Unknown keys are ignored because models volunteer a helpful `notes` field; a wrong *type* is
     * not, because coercing `"steps": "kotlin-basics"` into a list would hide the exact mistake the
     * caller has to report.
     */
    private val reader =
        mapper
            .readerFor(AiPlan::class.java)
            .without(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)

    /** Reads [text] as a plan, tolerating prose and code fences around the JSON object. */
    fun parse(text: String): AiPlanParseResult {
        val json =
            AiPlanJsonExtraction.findJsonObject(text)
                ?: return AiPlanParseResult.Invalid(noJsonMessage(text))
        return readPlan(json)
    }

    /** Distinguishes "the model sent nothing" from "what it sent has no object in it". */
    private fun noJsonMessage(text: String): String =
        if (text.isBlank()) {
            "The model returned no text to parse."
        } else {
            "No JSON object found in the model's reply."
        }

    private fun readPlan(json: String): AiPlanParseResult =
        try {
            AiPlanParseResult.Valid(reader.readValue(json))
        } catch (failure: JacksonException) {
            invalid(failure)
        }

    /**
     * Explains the failure without quoting the reply.
     *
     * Jackson's message is logged but never returned: it carries a column pointer and a fragment of
     * the document, and a plan's text will contain a learner's self-described skill gaps. Only the
     * stream-level failures - the document itself was broken - are described as such; everything
     * else was well-formed JSON that did not match the shape asked for.
     */
    private fun invalid(failure: JacksonException): AiPlanParseResult.Invalid {
        val what =
            if (failure is StreamReadException) {
                "the JSON in it is not well formed"
            } else {
                "it did not match the expected shape of an object with a `steps` list"
            }
        log.warn("Could not parse model plan ({}): {}", what, failure.originalMessage ?: failure.javaClass.simpleName)
        return AiPlanParseResult.Invalid("Could not parse the model's plan because $what.")
    }
}
