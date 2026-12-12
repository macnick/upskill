package com.proxify.upskill.skills.path

import com.proxify.upskill.skills.catalog.GoalType
import com.proxify.upskill.skills.llm.LlmFailureKind
import com.proxify.upskill.skills.profile.ProfileService
import com.proxify.upskill.skills.profile.api.CreateProfileRequest
import com.proxify.upskill.skills.profile.api.GoalRequest
import com.proxify.upskill.skills.profile.api.SkillAssessmentRequest
import com.proxify.upskill.skills.progress.ProgressService
import com.proxify.upskill.skills.support.FakeLlmClient
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.assertj.core.api.Assertions.catchThrowableOfType
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.context.annotation.Primary
import java.util.UUID

/**
 * Arguing about the order of a stored path: what the rules settle alone, what the model is asked, and
 * what becomes of a move when nobody is there to argue.
 *
 * As in [PathServiceFailureTest], exactly one bean is replaced. That substitution is what gives the
 * most important assertion here any meaning: "a prerequisite violation never asks the model" is a claim
 * about a request that was *not* made, which proves nothing unless a real client was in place to go
 * unasked. The paths asserted on are read back from H2, not the ones the service held in memory - a
 * move that happens in a local variable is a move the learner never gets.
 *
 * The fixture is a beginner's real 22-step path, so the positions in these tests mean something:
 * position 0 holds `kotlin-project-setup`, which three later steps require, and `kotlin-delegation` is
 * last with nothing depending on it.
 */
@SpringBootTest(properties = ["upskill.llm.api-key="])
@Import(ReorderProposalServiceTest.FakeClientConfig::class)
class ReorderProposalServiceTest {
    @Autowired
    private lateinit var service: ReorderProposalService

    @Autowired
    private lateinit var pathService: PathService

    @Autowired
    private lateinit var progressService: ProgressService

    @Autowired
    private lateinit var profileService: ProfileService

    @Autowired
    private lateinit var fake: FakeLlmClient

    private lateinit var profileId: UUID

    /**
     * A path for a fresh profile, and a fake that remembers nothing of the call which generated it, so
     * every count below counts only the proposal under test.
     */
    @BeforeEach
    fun generatePath() {
        profileId = profileService.create(beginner()).id
        pathService.generate(profileId)
        fake.reset()
    }

    // ------------------------------------------------------------ the hard rule, in code

    @Test
    fun `a move that breaks a prerequisite is refused and the model is never asked`() {
        val decision = service.propose(profileId, SETUP, newPosition = 5)

        assertThat(decision.verdict).isEqualTo(ReorderVerdict.REJECT)
        assertThat(decision.applied).isFalse()
        assertThat(decision.explanation)
            .contains("kotlin-values-and-types")
            .contains(SETUP)
            .contains("position")
        assertThat(fake.requestCount).isZero()
        assertThat(order()).startsWith(SETUP)
    }

    @Test
    fun `the reply says the rules decided a move that broke a prerequisite`() {
        val decision = service.propose(profileId, SETUP, newPosition = 5)

        assertThat(decision.notice).contains("rules").contains("no model")
        assertThat(fake.calls).isEmpty()
    }

    @Test
    fun `a move that would slide finished work out of its place is refused without the model`() {
        progressService.complete(profileId, SETUP)

        assertThatThrownBy { service.propose(profileId, LAST, newPosition = 0) }
            .isInstanceOf(ReorderValidationException::class.java)
            .hasMessageContaining(SETUP)
            .hasMessageContaining("done")

        assertThat(fake.requestCount).isZero()
        assertThat(order()).startsWith(SETUP)
    }

    @Test
    fun `the field named for an unhonourable move is the position, not the step`() {
        progressService.complete(profileId, SETUP)

        val failure =
            catchThrowableOfType(ReorderValidationException::class.java) {
                service.propose(profileId, LAST, newPosition = 0)
            }

        assertThat(failure.fieldName).isEqualTo("newPosition")
        assertThat(failure.profileId).isEqualTo(profileId)
        assertThat(failure.stepId).isEqualTo(LAST)
    }

    @Test
    fun `the slot next to a finished step is offered, so that move does reach the model`() {
        progressService.complete(profileId, SETUP)
        fake.answers(accept("Nothing stops you moving it up beside what you finished."))

        val decision = service.propose(profileId, LEGAL, newPosition = NEW_POSITION)

        assertThat(decision.applied).isTrue()
        assertThat(fake.requestCount).isEqualTo(1)
    }

    // ------------------------------------------------------------- no-ops and bad positions

    @Test
    fun `a move to the position the step already holds is a bad request, not a verdict`() {
        val current = order().indexOf(LEGAL)

        assertThatThrownBy { service.propose(profileId, LEGAL, newPosition = current) }
            .isInstanceOf(ReorderValidationException::class.java)
            .hasMessageContaining("already at position $current")
            .hasMessageContaining("would not change")

        assertThat(fake.requestCount).isZero()
    }

    @Test
    fun `a position past the end of the path names the size the path really has`() {
        val size = order().size

        assertThatThrownBy { service.propose(profileId, LAST, newPosition = size) }
            .isInstanceOf(ReorderValidationException::class.java)
            .hasMessageContaining("outside the path")
            .hasMessageContaining("numbered 0 to ${size - 1}")

        assertThat(fake.requestCount).isZero()
    }

    @Test
    fun `a negative position is refused before anything else is considered`() {
        assertThatThrownBy { service.propose(profileId, LAST, newPosition = -1) }
            .isInstanceOf(ReorderValidationException::class.java)
            .hasMessageContaining("outside the path")

        assertThat(fake.requestCount).isZero()
    }

    @Test
    fun `a step that is not in this path cannot be moved`() {
        assertThatThrownBy { service.propose(profileId, "quantum-computing", newPosition = 1) }
            .isInstanceOf(ReorderStepNotFoundException::class.java)
            .hasMessageContaining("quantum-computing")

        assertThat(fake.requestCount).isZero()
    }

    @Test
    fun `a finished step cannot be moved anywhere`() {
        progressService.complete(profileId, SETUP)

        assertThatThrownBy { service.propose(profileId, SETUP, newPosition = 4) }
            .isInstanceOf(ReorderValidationException::class.java)
            .hasMessageContaining("$SETUP is already done")

        assertThat(fake.requestCount).isZero()
    }

    @Test
    fun `a profile with no path yet has no order to argue about`() {
        val empty = profileService.create(beginner()).id

        assertThatThrownBy { service.propose(empty, LAST, newPosition = 1) }
            .isInstanceOf(PathNotFoundException::class.java)
    }

    // ---------------------------------------------------------------- what the model decides

    @Test
    fun `an accepted move is applied and survives a read back`() {
        fake.answers(accept("Move it up - you will want it sooner than the catalog assumes."))

        val decision = service.propose(profileId, LEGAL, newPosition = NEW_POSITION)

        assertThat(decision.verdict).isEqualTo(ReorderVerdict.ACCEPT)
        assertThat(decision.applied).isTrue()
        assertThat(decision.notice).isNull()
        assertThat(decision.explanation).contains("want it sooner")
        assertThat(order()).startsWith(SETUP, LEGAL)
    }

    @Test
    fun `an applied move reorders the steps and touches nothing else`() {
        val before = pathService.get(profileId)
        fake.answers(accept("Fine."))

        service.propose(profileId, LEGAL, newPosition = NEW_POSITION)

        val after = pathService.get(profileId)
        assertThat(after.steps.map(ScheduledStep::stepId)).containsExactlyElementsOf(movedTo(LEGAL, NEW_POSITION))
        assertThat(after.steps).containsExactlyInAnyOrderElementsOf(before.steps)
        assertThat(after.totalMinutes).isEqualTo(before.totalMinutes)
        assertThat(after.estimatedDays).isEqualTo(before.estimatedDays)
        assertThat(after.minutesPerDay).isEqualTo(before.minutesPerDay)
        assertThat(after.skipped).isEqualTo(before.skipped)
    }

    @Test
    fun `a rejected move is explained by the model and changes nothing`() {
        val before = order()
        fake.answers(reject("That jumps over fundamentals you still owe yourself."))

        val decision = service.propose(profileId, LEGAL, newPosition = NEW_POSITION)

        assertThat(decision.verdict).isEqualTo(ReorderVerdict.REJECT)
        assertThat(decision.applied).isFalse()
        assertThat(decision.notice).isNull()
        assertThat(decision.explanation).contains("fundamentals")
        assertThat(order()).isEqualTo(before)
    }

    @Test
    fun `the model is asked about this move, with both orders in front of it`() {
        fake.answers(accept("Yes."))

        service.propose(profileId, LEGAL, newPosition = NEW_POSITION)

        val call = fake.calls.single()
        assertThat(call.system)
            .contains("NOT")
            .contains("prerequisites")
            .contains("\"verdict\"")
        assertThat(call.user)
            .contains("## CURRENT ORDER")
            .contains("## ORDER AFTER THE MOVE")
            .contains("## PROPOSED MOVE")
            .contains("Take $LEGAL from position")
            .contains("position 1")
    }

    // ------------------------------------------------ failure and nonsense from the model

    @Test
    fun `when the model never answers, the move the rules allowed is applied and the reply says so`() {
        fake.fails("Connect timed out", LlmFailureKind.TIMEOUT)

        val decision = service.propose(profileId, LEGAL, newPosition = NEW_POSITION)

        assertThat(decision.verdict).isEqualTo(ReorderVerdict.ACCEPT)
        assertThat(decision.applied).isTrue()
        assertThat(decision.explanation).contains("requirement")
        assertThat(decision.notice).contains("No model was available").contains("Connect timed out")
        assertThat(order()).startsWith(SETUP, LEGAL)
    }

    @Test
    fun `an outage is not retried, since a second call cannot repair it`() {
        fake.fails("Connection refused", LlmFailureKind.UNREACHABLE)

        service.propose(profileId, LEGAL, newPosition = NEW_POSITION)

        assertThat(fake.requestCount).isEqualTo(1)
    }

    @Test
    fun `nonsense is corrected once and the second answer decides`() {
        fake.answers("Keep it where it is.", reject("It would jump over the sequence the topics build in."))

        val decision = service.propose(profileId, LEGAL, newPosition = NEW_POSITION)

        assertThat(decision.verdict).isEqualTo(ReorderVerdict.REJECT)
        assertThat(decision.applied).isFalse()
        assertThat(fake.requestCount).isEqualTo(2)
        assertThat(fake.calls[1].user).contains("Your previous answer had these problems").contains("`verdict`")
    }

    @Test
    fun `nonsense twice falls back to the rules, within the two-call budget`() {
        fake.answers("Accept it, definitely.", "Still accept.")

        val decision = service.propose(profileId, LEGAL, newPosition = NEW_POSITION)

        assertThat(decision.verdict).isEqualTo(ReorderVerdict.ACCEPT)
        assertThat(decision.applied).isTrue()
        assertThat(decision.notice).contains("No model was available")
        assertThat(fake.requestCount).isEqualTo(2)
        assertThat(order()).startsWith(SETUP, LEGAL)
    }

    @Test
    fun `a verdict with no explanation is a defect the model hears about, not a rejection`() {
        fake.answers("""{"verdict":"REJECT"}""", accept("Now with the sentence you asked for."))

        val decision = service.propose(profileId, LEGAL, newPosition = NEW_POSITION)

        assertThat(decision.verdict).isEqualTo(ReorderVerdict.ACCEPT)
        assertThat(fake.calls[1].user).contains("`explanation`")
    }

    @Test
    fun `an empty reply counts as unreadable and spends the one retry`() {
        fake.answers("", "")

        val decision = service.propose(profileId, LEGAL, newPosition = NEW_POSITION)

        assertThat(decision.applied).isTrue()
        assertThat(decision.notice).contains("no text")
        assertThat(fake.requestCount).isEqualTo(2)
    }

    // ------------------------------------------------------------------- fixture plumbing

    private fun order(): List<String> = pathService.get(profileId).steps.map(ScheduledStep::stepId)

    /** What [order] looks like once [stepId] is lifted out and re-inserted at [to]. */
    private fun movedTo(
        stepId: String,
        to: Int,
    ): List<String> = ReorderRules.moved(order(), order().indexOf(stepId), to)

    private fun accept(explanation: String): String = """{"verdict":"ACCEPT","explanation":"$explanation"}"""

    private fun reject(explanation: String): String = """{"verdict":"REJECT","explanation":"$explanation"}"""

    /** A beginner aiming at the whole stack: the widest path there is, so positions are far apart. */
    private fun beginner(): CreateProfileRequest =
        CreateProfileRequest(
            goal =
                GoalRequest(
                    type = GoalType.STACK,
                    label = "Kotlin + Spring Boot backend",
                    targetSkillIds = listOf(TARGET_SKILL),
                    minutesPerDay = MINUTES_PER_DAY,
                ),
            skills = listOf(SkillAssessmentRequest(skillId = TARGET_SKILL, level = 1, years = 0.0)),
        )

    /**
     * The one substitution this class makes. [Primary] because
     * [com.proxify.upskill.skills.llm.HttpLlmClient] is still a bean; the reorder service is the code
     * under test, so the fake has to be the [com.proxify.upskill.skills.llm.LlmClient] it is given.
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

        /** Position 0 of the beginner's path, and required by three steps after it. */
        const val SETUP = "kotlin-project-setup"

        /** The last step of the path: nothing depends on it, but it needs a late step first. */
        const val LAST = "kotlin-delegation"

        /**
         * Position 2 of the beginner's path, needing only position 0. Moving it to position 1 breaks
         * no prerequisite and crosses no finished work, so it is the move that reaches the model.
         */
        const val LEGAL = "kotlin-values-and-types"

        /** Where [LEGAL] is moved to in the tests that expect a real argument to happen. */
        const val NEW_POSITION = 1
    }
}
