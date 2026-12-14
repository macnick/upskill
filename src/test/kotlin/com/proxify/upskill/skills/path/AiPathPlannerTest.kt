package com.proxify.upskill.skills.path

import ch.qos.logback.classic.Level
import com.proxify.upskill.skills.catalog.GoalType
import com.proxify.upskill.skills.catalog.LearningStep
import com.proxify.upskill.skills.catalog.Skill
import com.proxify.upskill.skills.catalog.SkillTaxonomy
import com.proxify.upskill.skills.catalog.StepCatalog
import com.proxify.upskill.skills.catalog.StepLevel
import com.proxify.upskill.skills.catalog.StepResource
import com.proxify.upskill.skills.gap.GapResult
import com.proxify.upskill.skills.gap.GapStep
import com.proxify.upskill.skills.llm.LlmClient
import com.proxify.upskill.skills.llm.LlmFailureKind
import com.proxify.upskill.skills.llm.LlmResult
import com.proxify.upskill.skills.profile.LearningGoal
import com.proxify.upskill.skills.profile.SkillAssessment
import com.proxify.upskill.skills.profile.SkillProfile
import com.proxify.upskill.skills.support.LogCapture
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import tools.jackson.databind.json.JsonMapper
import java.time.Instant
import java.util.UUID

/**
 * The model-in-the-loop planner, driven by a stub client that records every request.
 *
 * The stub is the point of this class: the two-call budget, the wording of the correction, and which
 * failures deserve a retry at all are properties of [AiPathPlanner], and no amount of asking a real
 * provider would establish them repeatably. The provider's own behaviour belongs to
 * [com.proxify.upskill.skills.llm.HttpLlmClient]'s tests.
 */
class AiPathPlannerTest {
    private val catalog =
        StepCatalog.of(
            listOf(
                step(id = "basics", level = StepLevel.BEGINNER, estMinutes = 30),
                step(id = "null-safety", level = StepLevel.BEGINNER, estMinutes = 20, prerequisites = listOf("basics")),
                step(
                    id = "collections",
                    level = StepLevel.INTERMEDIATE,
                    estMinutes = 45,
                    prerequisites = listOf("null-safety"),
                ),
                step(
                    id = "coroutines",
                    level = StepLevel.ADVANCED,
                    estMinutes = 60,
                    prerequisites = listOf("collections"),
                ),
            ),
            taxonomy,
        )

    private val client = StubLlmClient()

    private val planner =
        AiPathPlanner(client, AiPlanParser(mapper), AiPlanValidator(), FallbackPathPlanner(), catalog, taxonomy)

    // -------------------------------------------------------------- a good answer

    @Test
    fun `a valid model plan becomes an AI path with the model's own order and reasons`() {
        client.answer(planJson("basics", "null-safety", "collections"))

        val plan = planner.plan(gapOf(missing = listOf("basics", "null-safety", "collections")), profile(30))

        assertThat(plan.source).isEqualTo(PathSource.AI)
        assertThat(plan.notice).isNull()
        assertThat(plan.steps.map(PlannedStep::stepId)).containsExactly("basics", "null-safety", "collections")
        assertThat(plan.steps.map(PlannedStep::origin)).containsOnly(StepOrigin.AI)
        assertThat(plan.steps.first().why).isEqualTo("Start with the syntax.")
    }

    @Test
    fun `a model estimate never moves the totals - the catalog numbers do`() {
        client.answer(
            stepsJson(Triple("basics", 240, "a"), Triple("null-safety", 240, "b"), Triple("collections", 240, "c")),
        )

        val plan = planner.plan(gapOf(missing = listOf("basics", "null-safety", "collections")), profile(45))

        assertThat(plan.totalMinutes).isEqualTo(95)
        assertThat(plan.estimatedDays).isEqualTo(3)
    }

    @Test
    fun `a step the model explains away is listed as skipped with the model's reason`() {
        client.answer(
            """{"steps":[{"stepId":"basics","why":"a"},{"stepId":"null-safety","why":"b"}],""" +
                """"skipped":[{"stepId":"collections","reason":"You already write Python generators."}]}""",
        )

        val gap = gapOf(missing = listOf("basics", "null-safety"), skippable = listOf("collections"))

        val plan = planner.plan(gap, profile(30))

        assertThat(plan.steps.map(PlannedStep::stepId)).containsExactly("basics", "null-safety")
        assertThat(plan.skipped).containsExactly(GapStep("collections", "You already write Python generators."))
    }

    // -------------------------------------------------------------- omissions

    @Test
    fun `steps the model left out are scheduled back in, tagged ADDED, and the plan says so`() {
        client.answer(planJson("basics", "null-safety"))

        val plan = planner.plan(gapOf(missing = listOf("basics", "null-safety", "collections")), profile(30))

        assertThat(plan.source).isEqualTo(PathSource.AI)
        assertThat(plan.notice).isEqualTo("1 step the AI left out was added automatically")
        assertThat(plan.steps.map(PlannedStep::stepId)).containsExactly("basics", "null-safety", "collections")
        assertThat(plan.steps.map(PlannedStep::origin)).containsExactly(StepOrigin.AI, StepOrigin.AI, StepOrigin.ADDED)
    }

    @Test
    fun `an omitted prerequisite is placed ahead of the step that needs it`() {
        // The model schedules the last two steps and drops their prerequisite from the middle.
        client.answer(planJson("null-safety", "collections"))

        val plan = planner.plan(gapOf(missing = listOf("basics", "null-safety", "collections")), profile(30))

        assertThat(plan.steps.map(PlannedStep::stepId)).containsExactly("basics", "null-safety", "collections")
        assertThat(plan.steps.map(PlannedStep::origin)).containsExactly(StepOrigin.ADDED, StepOrigin.AI, StepOrigin.AI)
    }

    @Test
    fun `an omitted chain comes out base-first and the notice counts it`() {
        client.answer(planJson("basics"))

        val all = listOf("basics", "null-safety", "collections", "coroutines")

        val plan = planner.plan(gapOf(missing = all), profile(30))

        assertThat(plan.steps.map(PlannedStep::stepId)).containsExactlyElementsOf(all)
        assertThat(plan.notice).isEqualTo("3 steps the AI left out were added automatically")
    }

    @Test
    fun `an inserted step keeps the gap analysis reason, not a placeholder`() {
        client.answer(planJson("basics"))

        val plan = planner.plan(gapOf(missing = listOf("basics", "null-safety")), profile(30))

        assertThat(plan.steps.single { it.origin == StepOrigin.ADDED }.why).isEqualTo(missingReason("null-safety"))
    }

    @Test
    fun `a blank model reason falls back to the gap analysis wording`() {
        client.answer("""{"steps":[{"stepId":"basics","why":"   "}]}""")

        val plan = planner.plan(gapOf(missing = listOf("basics")), profile(30))

        assertThat(plan.steps.single().why).isEqualTo(missingReason("basics"))
    }

    // -------------------------------------------------------------- failures

    @Test
    fun `an unreachable provider goes straight to the rules without burning the retry`() {
        client.fail(reason = "Connect timed out", kind = LlmFailureKind.TIMEOUT)

        val plan = planner.plan(gapOf(missing = listOf("basics", "null-safety")), profile(30))

        assertThat(client.calls).hasSize(1)
        assertThat(plan.source).isEqualTo(PathSource.FALLBACK)
        assertThat(plan.notice).isEqualTo("AI planner unavailable, used rule-based plan: Connect timed out")
        assertThat(plan.steps.map(PlannedStep::origin)).containsOnly(StepOrigin.RULES)
        assertThat(plan.steps.map(PlannedStep::stepId)).containsExactly("basics", "null-safety")
    }

    @Test
    fun `an unconfigured key still produces a usable path`() {
        client.fail(reason = "No LLM API key configured", kind = LlmFailureKind.UNREACHABLE)

        val plan = planner.plan(gapOf(missing = listOf("basics")), profile(30))

        assertThat(plan.source).isEqualTo(PathSource.FALLBACK)
        assertThat(plan.notice).contains("No LLM API key configured")
    }

    @Test
    fun `a malformed answer is retried once with the problems named and the second answer wins`() {
        client.answer("this is not json at all").answer(planJson("basics"))

        val plan = planner.plan(gapOf(missing = listOf("basics")), profile(30))

        assertThat(client.calls).hasSize(2)
        assertThat(plan.source).isEqualTo(PathSource.AI)
        assertThat(secondPrompt()).contains("Your previous answer had these problems:")
    }

    @Test
    fun `a rule-breaking answer is retried with the exact violation named`() {
        client.answer(planJson("invented-step")).answer(planJson("basics"))

        val plan = planner.plan(gapOf(missing = listOf("basics")), profile(30))

        assertThat(client.calls).hasSize(2)
        assertThat(secondPrompt()).contains("'invented-step' is not in the curriculum")
        assertThat(secondPrompt().trimEnd()).endsWith("Fix them. Reply with the full corrected JSON object only.")
        assertThat(plan.source).isEqualTo(PathSource.AI)
    }

    @Test
    fun `two bad answers fall back and the path is still the deterministic one`() {
        client.answer("garbage one").answer("garbage two")

        val plan = planner.plan(gapOf(missing = listOf("basics", "null-safety")), profile(30))

        assertThat(client.calls).hasSize(2)
        assertThat(plan.source).isEqualTo(PathSource.FALLBACK)
        assertThat(plan.steps.map(PlannedStep::stepId)).containsExactly("basics", "null-safety")
        assertThat(plan.notice).startsWith("AI planner unavailable, used rule-based plan: ")
    }

    @Test
    fun `a provider that dies on the retry falls back too`() {
        client.answer("garbage").fail(reason = "Socket closed", kind = LlmFailureKind.UNREACHABLE)

        val plan = planner.plan(gapOf(missing = listOf("basics")), profile(30))

        assertThat(client.calls).hasSize(2)
        assertThat(plan.source).isEqualTo(PathSource.FALLBACK)
        assertThat(plan.notice).contains("Socket closed")
    }

    @Test
    fun `the correction carries every problem at once, since a second round trip does not exist`() {
        client.answer(TWO_PROBLEMS).answer(planJson("basics"))

        planner.plan(gapOf(missing = listOf("basics")), profile(30))

        assertThat(secondPrompt()).contains("'invented' is not in the curriculum").contains("appears more than once")
    }

    // -------------------------------------------------------------- budget

    @Test
    fun `nothing to learn means the model is never asked`() {
        val plan = planner.plan(gapOf(missing = emptyList(), known = listOf("basics")), profile(30))

        assertThat(client.calls).isEmpty()
        assertThat(plan.source).isEqualTo(PathSource.FALLBACK)
        assertThat(plan.notice).isNull()
        assertThat(plan.steps).isEmpty()
    }

    @Test
    fun `two calls is the ceiling however wrong the answers get`() {
        repeat(6) { client.answer("junk") }

        repeat(3) { planner.plan(gapOf(missing = listOf("basics", "null-safety")), profile(30)) }

        assertThat(client.calls).hasSize(6)
    }

    // -------------------------------------------------------------- logging

    @Test
    fun `one accepted plan logs one line naming the source, call count and duration`() {
        client.answer(planJson("basics"))

        LogCapture(AiPathPlanner::class.java).use { logs ->
            planner.plan(gapOf(missing = listOf("basics")), profile(30))

            val line = logs.messagesContaining(Level.INFO, "Path generated").single()
            assertThat(line).contains("source=AI").contains("llmCalls=1").contains("durationMs=")
        }
    }

    @Test
    fun `a retried plan logs the two calls it used`() {
        client.answer("junk").answer(planJson("basics"))

        LogCapture(AiPathPlanner::class.java).use { logs ->
            planner.plan(gapOf(missing = listOf("basics")), profile(30))

            assertThat(logs.messagesContaining(Level.INFO, "Path generated").single()).contains("llmCalls=2")
        }
    }

    @Test
    fun `a plan that never asked the model logs zero calls`() {
        LogCapture(AiPathPlanner::class.java).use { logs ->
            planner.plan(gapOf(missing = emptyList(), known = listOf("basics")), profile(30))

            val line = logs.messagesContaining(Level.INFO, "Path generated").single()
            assertThat(line).contains("source=FALLBACK").contains("llmCalls=0")
            assertThat(client.calls).isEmpty()
        }
    }

    // -------------------------------------------------------------- prompt

    @Test
    fun `the prompt shows skill names, the goal, and only the candidate ids`() {
        client.answer(planJson("basics"))

        planner.plan(gapOf(missing = listOf("basics", "null-safety"), known = listOf("collections")), profile(30))

        val call = client.calls.single()
        assertThat(call.system).contains("stepId").contains("skipped")
        assertThat(call.user).contains("## LEARNER PROFILE").contains("Kotlin")
        assertThat(call.user).contains("## GOAL").contains("Kotlin backend")
        assertThat(call.user).contains("basics | ").contains("null-safety | ")
        assertThat(call.user).doesNotContain("coroutines")
        assertThat(call.user).contains("## ALREADY COVERED").contains("collections")
    }

    @Test
    fun `the correction keeps the original ask so the model still has its instructions`() {
        client.answer("junk").answer(planJson("basics"))

        planner.plan(gapOf(missing = listOf("basics")), profile(30))

        assertThat(secondPrompt()).contains("## CANDIDATE STEPS").contains("Your previous answer had these problems:")
    }

    // -------------------------------------------------------------- helpers

    private fun secondPrompt(): String = client.calls[1].user

    /** A plan scheduling [ids] in the order given, each with a short reason. */
    private fun planJson(vararg ids: String): String =
        ids.joinToString(",", prefix = """{"steps":[""", postfix = "]}") {
            """{"stepId":"$it","why":"Start with the syntax."}"""
        }

    private fun stepsJson(vararg entries: Triple<String, Int, String>): String =
        entries.joinToString(",", prefix = """{"steps":[""", postfix = "]}") { (stepId, minutes, why) ->
            """{"stepId":"$stepId","why":"$why","estMinutes":$minutes}"""
        }

    private fun profile(minutesPerDay: Int): SkillProfile =
        SkillProfile(
            id = UUID.randomUUID(),
            createdAt = Instant.parse("2025-01-01T00:00:00Z"),
            goal = LearningGoal(GoalType.STACK, "Kotlin backend", listOf(KOTLIN), minutesPerDay),
            skills = listOf(SkillAssessment(skillId = KOTLIN, level = 3, years = 1.0)),
        )

    private fun gapOf(
        missing: List<String>,
        known: List<String> = emptyList(),
        skippable: List<String> = emptyList(),
    ): GapResult =
        GapResult(
            required = (missing + known + skippable).map { GapStep(it, REQUIRED_REASON) },
            known = known.map { GapStep(it, "You rate Kotlin 3/5, which covers $it.") },
            skippable = skippable.map { GapStep(it, "You rate Spring Boot 4/5, which covers $it.") },
            missing = missing.map { GapStep(it, missingReason(it)) },
        )

    private fun missingReason(stepId: String): String = "You have no Kotlin skill at level 3 or above for $stepId."

    /** Scripts the provider: [answer] and [fail] queue replies, [calls] records what was asked. */
    private class StubLlmClient : LlmClient {
        data class Call(
            val system: String,
            val user: String,
        )

        val calls = mutableListOf<Call>()
        private val replies = ArrayDeque<LlmResult>()

        fun answer(text: String): StubLlmClient = apply { replies.addLast(LlmResult.Success(text)) }

        fun fail(
            reason: String,
            kind: LlmFailureKind,
        ): StubLlmClient = apply { replies.addLast(LlmResult.Failure(reason, kind)) }

        override fun complete(
            system: String,
            user: String,
        ): LlmResult {
            calls += Call(system, user)
            return replies.removeFirstOrNull()
                ?: LlmResult.Failure("Stub has no scripted answer left", LlmFailureKind.EMPTY)
        }
    }

    private companion object {
        const val KOTLIN = 124
        const val REQUIRED_REASON = "Your goal targets Kotlin."

        /** Schedules one invented id and the same real id twice: two different rule violations. */
        const val TWO_PROBLEMS =
            """{"steps":[{"stepId":"invented","why":"a"},""" +
                """{"stepId":"basics","why":"b"},{"stepId":"basics","why":"c"}]}"""

        val mapper = JsonMapper.builder().build()

        val taxonomy =
            SkillTaxonomy.of(
                listOf(
                    Skill(id = KOTLIN, name = "Kotlin", parentId = null),
                    Skill(id = 80, name = "Spring Boot", parentId = KOTLIN),
                ),
            )

        fun step(
            id: String,
            level: StepLevel,
            estMinutes: Int,
            prerequisites: List<String> = emptyList(),
        ): LearningStep =
            LearningStep(
                id = id,
                title = "Title of $id",
                targetSkillId = KOTLIN,
                level = level,
                estMinutes = estMinutes,
                prerequisites = prerequisites,
                resources = listOf(StepResource("Kotlin docs", "https://kotlinlang.org/docs/home.html")),
            )
    }
}
