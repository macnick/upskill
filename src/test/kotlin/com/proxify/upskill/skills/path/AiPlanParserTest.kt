package com.proxify.upskill.skills.path

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import tools.jackson.databind.json.JsonMapper

/**
 * Reading model text into an [AiPlan]: the shapes a model actually produces, and the errors that
 * come back when it produces something else.
 */
class AiPlanParserTest {
    private val parser = AiPlanParser(JsonMapper.builder().build())

    private fun validPlan(result: AiPlanParseResult): AiPlan {
        assertThat(result).isInstanceOf(AiPlanParseResult.Valid::class.java)
        return (result as AiPlanParseResult.Valid).plan
    }

    private fun errorOf(result: AiPlanParseResult): String {
        assertThat(result).isInstanceOf(AiPlanParseResult.Invalid::class.java)
        val invalid = result as AiPlanParseResult.Invalid
        assertThat(invalid.errors).hasSize(1)
        return invalid.errors.single()
    }

    @Test
    fun `reads a plain plan object`() {
        val plan = validPlan(parser.parse("""{"steps":[{"stepId":"a","why":"start here","estMinutes":30}]}"""))

        assertThat(plan.steps).containsExactly(AiStep(stepId = "a", why = "start here", estMinutes = 30))
        assertThat(plan.skipped).isNull()
    }

    @Test
    fun `reads both lists with their entries in order`() {
        val plan =
            validPlan(
                parser.parse(
                    """
                    {
                      "steps": [{"stepId": "a", "estMinutes": 30}, {"stepId": "b"}],
                      "skipped": [{"stepId": "c", "reason": "You know Java."}]
                    }
                    """.trimIndent(),
                ),
            )

        assertThat(plan.steps?.map(AiStep::stepId)).containsExactly("a", "b")
        assertThat(plan.skipped).containsExactly(AiSkip(stepId = "c", reason = "You know Java."))
    }

    @Test
    fun `reads a plan wrapped in a markdown code fence`() {
        val text =
            """
            Here is the plan you asked for:
            ```json
            {"steps": [{"stepId": "kotlin-basics", "why": "Foundation", "estMinutes": 45}]}
            ```
            I kept it short on purpose.
            """.trimIndent()

        val plan = validPlan(parser.parse(text))

        assertThat(plan.steps)
            .containsExactly(AiStep(stepId = "kotlin-basics", why = "Foundation", estMinutes = 45))
    }

    @Test
    fun `reads a plan with prose before and after the object`() {
        val plan = validPlan(parser.parse("""Sure! {"steps":[{"stepId":"a"}]} Hope that helps."""))

        assertThat(plan.steps?.map(AiStep::stepId)).containsExactly("a")
    }

    @Test
    fun `accepts the snake_case field name a model reaches for`() {
        val plan = validPlan(parser.parse("""{"steps":[{"step_id":"a","est_minutes":25}]}"""))

        assertThat(plan.steps).containsExactly(AiStep(stepId = "a", estMinutes = 25))
    }

    @Test
    fun `ignores keys the contract does not define`() {
        val plan = validPlan(parser.parse("""{"steps":[{"stepId":"a"}],"confidence":"high","notes":[]}"""))

        assertThat(plan.steps?.map(AiStep::stepId)).containsExactly("a")
    }

    @Test
    fun `a brace inside a string does not end the object early`() {
        val plan = validPlan(parser.parse("""{"steps":[{"stepId":"a","why":"ends with {"}]}"""))

        assertThat(plan.steps?.single()?.why).isEqualTo("ends with {")
    }

    @Test
    fun `an escaped quote inside a string does not end the string`() {
        val plan = validPlan(parser.parse("""{"steps":[{"stepId":"a","reason":"say \"go\""}]}"""))

        assertThat(plan.steps?.single()?.stepId).isEqualTo("a")
    }

    @Test
    fun `empty text is rejected`() {
        assertThat(errorOf(parser.parse("   "))).isEqualTo("The model returned no text to parse.")
    }

    @Test
    fun `text with no object at all is rejected`() {
        val error = errorOf(parser.parse("I cannot plan this without more information."))

        assertThat(error).isEqualTo("No JSON object found in the model's reply.")
    }

    @Test
    fun `an array of plans is rejected because no object is opened`() {
        assertThat(errorOf(parser.parse("""[{"steps":[]}]"""))).isEqualTo("No JSON object found in the model's reply.")
    }

    @Test
    fun `an unclosed object is rejected`() {
        val error = errorOf(parser.parse("""{"steps":[{"stepId":"a"}"""))

        assertThat(error).isEqualTo("No JSON object found in the model's reply.")
    }

    @Test
    fun `broken JSON inside the object is reported as malformed, without quoting the reply`() {
        val error = errorOf(parser.parse("""{"steps": [ {"stepId": } ]}"""))

        assertThat(error).contains("not well formed")
    }

    @Test
    fun `a structurally wrong type is reported as the wrong shape`() {
        val error = errorOf(parser.parse("""{"steps":"kotlin-basics"}"""))

        assertThat(error).contains("expected shape")
    }

    @Test
    fun `an error message never repeats the learner's text`() {
        val secret = "I struggle with dependency injection"
        val error = errorOf(parser.parse("""{"steps": [ {"stepId": $secret} ]}"""))

        assertThat(error).doesNotContain(secret)
    }
}
