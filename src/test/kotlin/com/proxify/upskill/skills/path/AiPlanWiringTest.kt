package com.proxify.upskill.skills.path

import com.proxify.upskill.skills.catalog.GoalType
import com.proxify.upskill.skills.catalog.StepCatalog
import com.proxify.upskill.skills.gap.GapAnalysisService
import com.proxify.upskill.skills.gap.GapResult
import com.proxify.upskill.skills.gap.GapStep
import com.proxify.upskill.skills.profile.LearningGoal
import com.proxify.upskill.skills.profile.SkillAssessment
import com.proxify.upskill.skills.profile.SkillProfile
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import java.time.Instant
import java.util.UUID

/**
 * The parser, validator and planner exactly as the running application builds them.
 *
 * The other tests in this package construct their own
 * [mapper][tools.jackson.databind.json.JsonMapper], which proves the logic but not the wiring: the
 * production mapper comes from Spring Boot's Jackson auto-configuration, and if that one were
 * missing the Kotlin module the unit tests would stay green while every real model response failed
 * to deserialize.
 */
@SpringBootTest
class AiPlanWiringTest(
    @Autowired private val parser: AiPlanParser,
    @Autowired private val validator: AiPlanValidator,
    @Autowired private val planner: AiPathPlanner,
    @Autowired private val gapAnalysis: GapAnalysisService,
    @Autowired private val catalog: StepCatalog,
) {
    @Test
    fun `the container's parser reads a plan`() {
        val result = parser.parse("""{"steps":[{"stepId":"a","why":"Start here","estMinutes":30}]}""")

        assertThat(result).isInstanceOf(AiPlanParseResult.Valid::class.java)
        assertThat((result as AiPlanParseResult.Valid).plan.steps)
            .containsExactly(AiStep(stepId = "a", why = "Start here", estMinutes = 30))
    }

    @Test
    fun `the container's parser reports a bad reply instead of throwing`() {
        assertThat(parser.parse("not json at all")).isInstanceOf(AiPlanParseResult.Invalid::class.java)
    }

    @Test
    fun `the container can build the planner from the real client, parser and catalogs`() {
        // With no key configured the client answers "unreachable" without any HTTP, so this exercises
        // the whole AI chain and lands on the rule-based plan - the behaviour a fresh checkout has.
        val profile =
            SkillProfile(
                id = UUID.randomUUID(),
                createdAt = Instant.parse("2025-01-01T00:00:00Z"),
                goal = LearningGoal(GoalType.STACK, "Kotlin backend", listOf(124), 45),
                skills = listOf(SkillAssessment(skillId = 124, level = 1, years = 0.0)),
            )

        val plan = planner.plan(gapAnalysis.analyse(profile), profile)

        assertThat(plan.source).isEqualTo(PathSource.FALLBACK)
        assertThat(plan.notice).startsWith("AI planner unavailable, used rule-based plan: ")
        assertThat(plan.steps).isNotEmpty()
    }

    @Test
    fun `the container's validator checks against the shipped catalog`() {
        val gap =
            GapResult(
                required = emptyList(),
                known = emptyList(),
                skippable = emptyList(),
                missing = listOf(GapStep("a", "Your goal targets Kotlin.")),
            )

        val result = validator.validate(AiPlan(steps = listOf(AiStep(stepId = "ghost"))), gap, catalog)

        assertThat(result).isInstanceOf(AiPlanValidationResult.Invalid::class.java)
        assertThat((result as AiPlanValidationResult.Invalid).messages.single()).contains("ghost")
    }
}
