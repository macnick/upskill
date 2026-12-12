package com.proxify.upskill.skills.path

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import tools.jackson.databind.json.JsonMapper

/**
 * Reading model text into a verdict on a proposed move.
 *
 * The interesting cases are all about *not* inventing a verdict. A reply that names no verdict, or
 * names one outside ACCEPT/REJECT, is refused rather than guessed at, because the caller's fallback
 * for a refused reply is to apply the move - so a parser that read `"verdict":"OK"` as agreement would
 * move a learner's path on a word that means nothing.
 */
class ReorderJudgementParserTest {
    private val parser = ReorderJudgementParser(JsonMapper.builder().build())

    private fun saidOf(result: ReorderJudgement): ReorderJudgement.Said {
        assertThat(result).isInstanceOf(ReorderJudgement.Said::class.java)
        return result as ReorderJudgement.Said
    }

    private fun problemsOf(result: ReorderJudgement): List<String> {
        assertThat(result).isInstanceOf(ReorderJudgement.Unreadable::class.java)
        val unreadable = result as ReorderJudgement.Unreadable
        assertThat(unreadable.problems).isNotEmpty().allMatch(String::isNotBlank)
        return unreadable.problems
    }

    @Test
    fun `reads an accept verdict with its explanation`() {
        val said = saidOf(parser.parse("""{"verdict":"ACCEPT","explanation":"Move it up, you will need it early."}"""))

        assertThat(said.verdict).isEqualTo(ReorderVerdict.ACCEPT)
        assertThat(said.explanation).isEqualTo("Move it up, you will need it early.")
    }

    @Test
    fun `reads a reject verdict in lower case and with stray spaces`() {
        val said = saidOf(parser.parse("""{ "verdict" : " reject " , "explanation":"It delays your goal." }"""))

        assertThat(said.verdict).isEqualTo(ReorderVerdict.REJECT)
        assertThat(said.explanation).isEqualTo("It delays your goal.")
    }

    @Test
    fun `reads a verdict wrapped in a code fence`() {
        val fenced =
            """
            Here is my answer:
            ```json
            {"verdict":"REJECT","explanation":"That jumps over the fundamentals."}
            ```
            """.trimIndent()

        assertThat(saidOf(parser.parse(fenced)).verdict).isEqualTo(ReorderVerdict.REJECT)
    }

    @Test
    fun `ignores keys the contract did not ask for`() {
        val said =
            saidOf(
                parser.parse(
                    """{"verdict":"ACCEPT","explanation":"Fine.","confidence":0.9,"notes":["ignored"]}""",
                ),
            )

        assertThat(said.verdict).isEqualTo(ReorderVerdict.ACCEPT)
    }

    @Test
    fun `refuses a verdict word we do not recognise`() {
        val problems = problemsOf(parser.parse("""{"verdict":"MAYBE","explanation":"Not sure."}"""))

        assertThat(problems.single()).contains("`verdict`").contains("ACCEPT").contains("REJECT")
    }

    @Test
    fun `refuses a reply with no verdict at all`() {
        val problems = problemsOf(parser.parse("""{"explanation":"It looks fine to me."}"""))

        assertThat(problems.single()).contains("`verdict`")
    }

    @Test
    fun `refuses a verdict with no explanation`() {
        val problems = problemsOf(parser.parse("""{"verdict":"ACCEPT","explanation":"   "}"""))

        assertThat(problems.single()).contains("`explanation`")
    }

    @Test
    fun `reports every defect at once so one retry can fix them all`() {
        val problems = problemsOf(parser.parse("""{"verdict":"YES"}"""))

        assertThat(problems).hasSize(2)
    }

    @Test
    fun `refuses text with no JSON object in it`() {
        assertThat(problemsOf(parser.parse("I think you should keep the order as it is.")).single())
            .contains("No JSON object")
    }

    @Test
    fun `distinguishes an empty reply from a reply with no object in it`() {
        assertThat(problemsOf(parser.parse("   ")).single()).contains("no text")
    }

    @Test
    fun `refuses a broken document without quoting it back`() {
        val brokenDocument = """{"verdict":"ACCEPT" "explanation":"keep going here"}"""
        val problems = problemsOf(parser.parse(brokenDocument))

        assertThat(problems.single()).contains("not well formed").doesNotContain("unclosed")
    }
}
