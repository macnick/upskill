package com.proxify.upskill.skills.path

import ch.qos.logback.classic.Level
import com.proxify.upskill.skills.catalog.GoalType
import com.proxify.upskill.skills.profile.ProfileService
import com.proxify.upskill.skills.profile.api.CreateProfileRequest
import com.proxify.upskill.skills.profile.api.GoalRequest
import com.proxify.upskill.skills.profile.api.SkillAssessmentRequest
import com.proxify.upskill.skills.support.LogCapture
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest

/**
 * The end-to-end promise of a boot without a key: the application runs, and a path comes back
 * rule-based with a notice that says why.
 *
 * The base URL points at port 9, where nothing listens. That makes the wording of the notice the
 * evidence: were the client to reach the network it would fail with a connection error and the notice
 * would name that instead of the missing key. So this asserts "no request was made" through the only
 * channel that survives either outcome, which a mock server could not show - a mock answers whatever
 * number you dial it.
 *
 * The single INFO line each generation leaves behind is asserted in the same breath, because a path
 * that silently used no model and one that logged it are different products.
 */
@SpringBootTest(
    properties =
        [
            "upskill.llm.api-key=",
            "upskill.llm.base-url=http://127.0.0.1:9/v1",
        ],
)
class BlankKeyPathTest {
    @Autowired
    private lateinit var pathService: PathService

    @Autowired
    private lateinit var profileService: ProfileService

    @Test
    fun `a profile with no key gets a rule-based path that says the key is missing`() {
        val profile = profileService.create(beginnerRequest())
        val generated = pathService.generate(profile.id)

        assertThat(generated.source).isEqualTo(PathSource.FALLBACK)
        assertThat(requireNotNull(generated.notice)).startsWith("AI planner unavailable, used rule-based plan: ")
        assertThat(generated.notice).contains("No API key configured")
        assertThat(generated.steps).isNotEmpty()
        assertThat(pathService.get(profile.id)).isEqualTo(generated)
    }

    @Test
    fun `a generation logs one line naming the source and how much the model was asked`() {
        val profile = profileService.create(beginnerRequest())

        LogCapture(AiPathPlanner::class.java).use { logs ->
            pathService.generate(profile.id)

            val line = logs.messagesContaining(Level.INFO, "Path generated").single()
            assertThat(line).contains("source=FALLBACK").contains("llmCalls=1").contains("durationMs=")
        }
    }

    /** A learner with nothing covered, so the gap analysis has real work to schedule. */
    private fun beginnerRequest(): CreateProfileRequest =
        CreateProfileRequest(
            goal =
                GoalRequest(
                    type = GoalType.STACK,
                    label = "Kotlin + Spring Boot backend",
                    targetSkillIds = listOf(TARGET_SKILL),
                    minutesPerDay = 30,
                ),
            skills = listOf(SkillAssessmentRequest(skillId = TARGET_SKILL, level = 1, years = 0.0)),
        )

    private companion object {
        const val TARGET_SKILL = 124
    }
}
