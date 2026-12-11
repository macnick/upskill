package com.proxify.upskill.skills.path

import com.proxify.upskill.skills.catalog.GoalType
import com.proxify.upskill.skills.catalog.StepCatalog
import com.proxify.upskill.skills.gap.GapAnalysisService
import com.proxify.upskill.skills.gap.GapStep
import com.proxify.upskill.skills.llm.LlmFailureKind
import com.proxify.upskill.skills.profile.ProfileService
import com.proxify.upskill.skills.profile.SkillProfile
import com.proxify.upskill.skills.profile.api.CreateProfileRequest
import com.proxify.upskill.skills.profile.api.GoalRequest
import com.proxify.upskill.skills.profile.api.SkillAssessmentRequest
import com.proxify.upskill.skills.support.FakeLlmClient
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.context.annotation.Primary

/**
 * What [PathService] stores when the model is wrong, out of order, invents things, or never answers.
 *
 * Everything is the production chain - the shipped catalog, the real gap analysis, the real parser
 * and validator, a real H2 round trip - with exactly one substitution: [FakeLlmClient] for
 * [com.proxify.upskill.skills.llm.LlmClient]. That substitution is what makes cases 3, 4 and 7 worth
 * running at all. They are not really about the fallback planner, which has its own tests; they are
 * about *this* service choosing to use it and storing its answer honestly. Stubbing the planner or
 * the repository would assert nothing about either decision.
 *
 * Because the service is what persists, the interesting assertions are made twice: on the path
 * [PathService.generate] returns and on the one [PathService.get] reads back. A path that is right
 * in memory and wrong on disk is a path nobody sees.
 */
@SpringBootTest(properties = ["upskill.llm.api-key="])
@Import(PathServiceFailureTest.FakeClientConfig::class)
class PathServiceFailureTest {
    @Autowired
    private lateinit var service: PathService

    @Autowired
    private lateinit var profileService: ProfileService

    @Autowired
    private lateinit var gapAnalysis: GapAnalysisService

    @Autowired
    private lateinit var fallback: FallbackPathPlanner

    @Autowired
    private lateinit var catalog: StepCatalog

    @Autowired
    private lateinit var fake: FakeLlmClient

    /**
     * The fake is a bean, so it is shared by every test in this class; a call count is only
     * meaningful if it starts at zero.
     */
    @BeforeEach
    fun clearFake() {
        fake.reset()
    }

    @Test
    fun `case 1 a valid model plan gives source AI`() {
        val profile = createProfile()
        fake.answers(planJson(orderOf(profile)))

        val path = service.generate(profile.id)

        assertThat(path.source).isEqualTo(PathSource.AI)
        assertThat(path.notice).isNull()
        assertThat(path.steps.map(ScheduledStep::stepId)).containsExactlyElementsOf(orderOf(profile))
        assertThat(path.steps).allMatch { it.origin == StepOrigin.AI }
        assertThat(service.get(profile.id)).isEqualTo(path)
    }

    @Test
    fun `case 2 invalid JSON followed by a valid retry gives source AI in exactly two calls`() {
        val profile = createProfile()
        fake.answers(NOT_JSON, planJson(orderOf(profile)))

        val path = service.generate(profile.id)

        assertThat(path.source).isEqualTo(PathSource.AI)
        assertThat(fake.requestCount).isEqualTo(2)
        assertThat(fake.calls.last().user).contains("Your previous answer had these problems:")
        assertThat(service.get(profile.id).source).isEqualTo(PathSource.AI)
    }

    @Test
    fun `case 3 invalid JSON twice gives source FALLBACK in exactly two calls`() {
        val profile = createProfile()
        fake.answers(NOT_JSON, BROKEN_JSON)

        val path = service.generate(profile.id)

        assertThat(path.source).isEqualTo(PathSource.FALLBACK)
        assertThat(fake.requestCount).isEqualTo(2)
        assertThat(path.notice).startsWith(FALLBACK_NOTICE)
        assertThatStoredAsRules(path)
    }

    @Test
    fun `case 4 a timeout gives source FALLBACK in exactly one call`() {
        val profile = createProfile()
        fake.fails(reason = "Read timed out after 10000ms", kind = LlmFailureKind.TIMEOUT)

        val path = service.generate(profile.id)

        // One call where a wrong answer gets two: a provider that never answered cannot be improved
        // by being asked again, so the retry exists only for answers that can be corrected.
        assertThat(fake.requestCount).isEqualTo(1)
        assertThat(path.source).isEqualTo(PathSource.FALLBACK)
        assertThat(path.notice).startsWith(FALLBACK_NOTICE).contains("Read timed out")
        assertThatStoredAsRules(path)
    }

    // Case 5 asks about an unknown "prerequisite/step id". A plan carries no prerequisites of its own
    // - the model names step ids and the catalog owns the graph - so an id can be unknown in the two
    // places this service reads one: the steps it schedules, and the skips it justifies omissions
    // with. Separate rules and separate messages, so both are covered. An id in either place is
    // retried once and, if unchanged, rejected: nothing the curriculum does not contain can reach a
    // learner's path.
    @Test
    fun `case 5a an id the curriculum does not contain is retried, then falls back`() {
        val profile = createProfile()
        val ghosted = listOf(GHOST_STEP) + orderOf(profile)
        fake.answers(planJson(ghosted), planJson(ghosted))

        val path = service.generate(profile.id)

        assertThat(fake.requestCount).isEqualTo(2)
        assertThat(fake.calls.last().user).contains(GHOST_STEP).contains("not in the curriculum")
        assertThat(path.source).isEqualTo(PathSource.FALLBACK)
        assertThat(path.steps.map(ScheduledStep::stepId)).doesNotContain(GHOST_STEP)
        assertThatStoredAsRules(path)
    }

    @Test
    fun `case 5b an unknown id named as the reason to skip something is retried, then falls back`() {
        val profile = createProfile()
        val order = orderOf(profile)
        val claimsGhostSkip = planJson(order, skipped = listOf(GHOST_STEP to "Covered by your experience."))
        fake.answers(claimsGhostSkip, claimsGhostSkip)

        val path = service.generate(profile.id)

        assertThat(fake.requestCount).isEqualTo(2)
        assertThat(fake.calls.last().user).contains(GHOST_STEP).contains("not in the curriculum")
        assertThat(path.source).isEqualTo(PathSource.FALLBACK)
        assertThat(path.skipped.map(SkippedStep::stepId)).doesNotContain(GHOST_STEP)
        assertThatStoredAsRules(path)
    }

    @Test
    fun `case 6 a skip the gap analysis did not clear is rejected rather than dropping the work`() {
        val profile = createProfile()
        val order = orderOf(profile)
        // The model schedules everything except the first step and claims the learner can skip it.
        // Nothing is cleared for this profile, so that claim would quietly delete real curriculum.
        val claims = listOf(order.first() to "You already know this.")
        fake.answers(planJson(order.drop(1), claims), planJson(order.drop(1), claims))

        val path = service.generate(profile.id)

        assertThat(fake.requestCount).isEqualTo(2)
        assertThat(fake.calls.last().user).contains(order.first()).contains("cannot be skipped")
        assertThat(path.source).isEqualTo(PathSource.FALLBACK)
        assertThat(path.skipped.map(SkippedStep::stepId)).doesNotContain(order.first())
        assertThatStoredAsRules(path)
    }

    @Test
    fun `case 7 the stored fallback path is identical to the deterministic planner's own output`() {
        val profile = createProfile()
        val expected = fallback.plan(gapAnalysis.analyse(profile), profile, catalog)
        fake.answers(NOT_JSON, BROKEN_JSON)

        val path = service.generate(profile.id)
        val stored = service.get(profile.id)

        // Two code paths - planner-to-service and planner-to-database - must land on one answer.
        assertThat(path.steps.map(ScheduledStep::stepId)).isEqualTo(expected.steps)
        assertThat(path.skipped.map(SkippedStep::stepId)).isEqualTo(expected.skipped.map(GapStep::stepId))
        assertThat(path.totalMinutes).isEqualTo(expected.totalMinutes)
        assertThat(path.estimatedDays).isEqualTo(expected.estimatedDays)
        assertThat(stored.steps.map(ScheduledStep::stepId)).isEqualTo(expected.steps)
        assertThat(stored.totalMinutes).isEqualTo(expected.totalMinutes)
        assertThat(stored.estimatedDays).isEqualTo(expected.estimatedDays)
    }

    // -------------------------------------------------------------- helpers

    /**
     * The rule-based path as stored: non-empty, all TODO, and every step tagged
     * [StepOrigin.RULES], so a plan no model chose never presents itself as one that was chosen.
     */
    private fun assertThatStoredAsRules(path: StoredPath) {
        val steps = service.get(path.profileId).steps

        assertThat(steps).isNotEmpty()
        assertThat(steps.map(ScheduledStep::status)).containsOnly(StepStatus.TODO)
        assertThat(steps).allMatch { it.origin == StepOrigin.RULES }
    }

    /** The order the deterministic planner chooses for [profile], which is a legal model answer. */
    private fun orderOf(profile: SkillProfile): List<String> {
        val gap = gapAnalysis.analyse(profile)
        return fallback.plan(gap, profile, catalog).steps
    }

    /** The model's answer: [ids] scheduled in the order given, plus any [skipped] claims. */
    private fun planJson(
        ids: List<String>,
        skipped: List<Pair<String, String>> = emptyList(),
    ): String {
        val steps = ids.joinToString(",") { """{"stepId":"$it","why":"Worth doing first."}""" }
        val skips = skipped.joinToString(",") { (stepId, reason) -> """{"stepId":"$stepId","reason":"$reason"}""" }
        return if (skips.isEmpty()) {
            """{"steps":[$steps]}"""
        } else {
            """{"steps":[$steps],"skipped":[$skips]}"""
        }
    }

    /**
     * A beginner aiming at the whole stack: nothing is covered, so every step the goal asks for is
     * missing and any skip the model claims is false.
     */
    private fun createProfile(): SkillProfile =
        profileService.create(
            CreateProfileRequest(
                goal =
                    GoalRequest(
                        type = GoalType.STACK,
                        label = "Kotlin + Spring Boot backend",
                        targetSkillIds = listOf(TARGET_SKILL),
                        minutesPerDay = MINUTES_PER_DAY,
                    ),
                skills = listOf(SkillAssessmentRequest(skillId = TARGET_SKILL, level = 1, years = 0.0)),
            ),
        )

    /**
     * The one substitution this class makes. [Primary] because
     * [com.proxify.upskill.skills.llm.HttpLlmClient] is still a bean; the planner is the code under
     * test, so the fake has to be the [com.proxify.upskill.skills.llm.LlmClient] it is given.
     */
    @TestConfiguration
    class FakeClientConfig {
        @Bean
        @Primary
        fun fakeLlmClient(): FakeLlmClient = FakeLlmClient()
    }

    private companion object {
        const val TARGET_SKILL = 124
        const val MINUTES_PER_DAY = 45
        const val FALLBACK_NOTICE = "AI planner unavailable, used rule-based plan: "

        const val NOT_JSON = "I would rather not answer in JSON today."
        const val BROKEN_JSON = """{"steps": [ this is not valid json }"""

        /** An id the curriculum does not contain. */
        const val GHOST_STEP = "kotlin-ghost"
    }
}
