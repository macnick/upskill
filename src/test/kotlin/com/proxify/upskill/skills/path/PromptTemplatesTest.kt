package com.proxify.upskill.skills.path

import com.proxify.upskill.skills.catalog.GoalType
import com.proxify.upskill.skills.catalog.LearningStep
import com.proxify.upskill.skills.catalog.Skill
import com.proxify.upskill.skills.catalog.SkillTaxonomy
import com.proxify.upskill.skills.catalog.StepCatalog
import com.proxify.upskill.skills.catalog.StepLevel
import com.proxify.upskill.skills.catalog.StepResource
import com.proxify.upskill.skills.gap.GapResult
import com.proxify.upskill.skills.gap.GapStep
import com.proxify.upskill.skills.profile.LearningGoal
import com.proxify.upskill.skills.profile.SkillAssessment
import com.proxify.upskill.skills.profile.SkillProfile
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.Instant
import java.util.UUID

/**
 * The prompts a model actually receives.
 *
 * A prompt cannot be proven good, but it can be proven not to lie: that the ids it offers are exactly
 * the ones the validator will accept, that a learner's skills appear under the names a human would
 * recognise rather than bare numbers, and that the correction message tells the model to fix *its*
 * answer rather than start a new conversation.
 */
class PromptTemplatesTest {
    private val catalog =
        StepCatalog.of(
            listOf(
                step(id = "basics", title = "Kotlin basics", minutes = 30, level = StepLevel.BEGINNER),
                step(
                    id = "null-safety",
                    title = "Null safety",
                    minutes = 20,
                    level = StepLevel.BEGINNER,
                    prerequisites = listOf("basics"),
                ),
                step(
                    id = "spring-data",
                    title = "Spring Data",
                    minutes = 50,
                    level = StepLevel.INTERMEDIATE,
                    targetSkill = SPRING,
                ),
            ),
            taxonomy,
        )

    private val gap =
        GapResult(
            required = listOf(gapStep("basics"), gapStep("null-safety")),
            known = listOf(GapStep("spring-data", "You rate Spring Boot 4/5, which covers persistence.")),
            skippable = emptyList(),
            missing = listOf(gapStep("basics"), gapStep("null-safety")),
        )

    private val profile =
        SkillProfile(
            id = UUID.randomUUID(),
            createdAt = Instant.parse("2025-01-01T00:00:00Z"),
            goal = LearningGoal(GoalType.STACK, "Kotlin backend", listOf(SPRING), 25),
            skills = listOf(SkillAssessment(skillId = SPRING, level = 4, years = 2.5)),
        )

    @Test
    fun `the system prompt fixes the role, the closed id set and the exact json shape`() {
        val system = PromptTemplates.SYSTEM

        assertThat(system).contains("ONLY use ids from that list")
        assertThat(system).contains(EXACT_SHAPE)
    }

    @Test
    fun `the profile section names skills instead of printing bare ids`() {
        val prompt = PromptTemplates.userMessage(profile, taxonomy, gap, catalog)

        assertThat(prompt).contains("## LEARNER PROFILE")
        assertThat(prompt).contains("Spring Boot")
        assertThat(prompt).contains("level 4/5").contains("2.5 years")
    }

    @Test
    fun `the goal states the target by name and the pace the learner committed to`() {
        val prompt = PromptTemplates.userMessage(profile, taxonomy, gap, catalog)

        assertThat(prompt).contains("## GOAL").contains("Kotlin backend")
        assertThat(prompt).contains("Spring Boot").contains("25 minutes a day")
    }

    @Test
    fun `the candidate list offers exactly the missing ids with their prerequisites and estimates`() {
        val prompt = PromptTemplates.userMessage(profile, taxonomy, gap, catalog)

        assertThat(prompt).contains("## CANDIDATE STEPS (the only ids you may schedule)")
        val candidates = sectionOf(prompt, "## CANDIDATE STEPS")

        assertThat(candidates).contains("- basics | Kotlin basics | prerequisites: none | estMinutes: 30")
        assertThat(candidates).contains("- null-safety | Null safety | prerequisites: basics | estMinutes: 20")
        assertThat(candidates).doesNotContain("spring-data")
    }

    @Test
    fun `each candidate carries the reason the gap analysis gave for it`() {
        val prompt = PromptTemplates.userMessage(profile, taxonomy, gap, catalog)

        assertThat(prompt).contains("why you need it: Your goal targets Kotlin.")
    }

    @Test
    fun `covered steps are offered as the only source of skips, with their reasons`() {
        val prompt = PromptTemplates.userMessage(profile, taxonomy, gap, catalog)

        assertThat(prompt).contains("""## ALREADY COVERED (the only ids you may put in "skipped")""")
        assertThat(prompt).contains("- spring-data | Spring Data | You rate Spring Boot 4/5, which covers persistence.")
    }

    @Test
    fun `when nothing is covered the prompt says so rather than leaving the section out`() {
        val prompt =
            PromptTemplates.userMessage(
                profile,
                taxonomy,
                gap.copy(known = emptyList(), skippable = emptyList()),
                catalog,
            )

        assertThat(prompt).contains("- (none: nothing can be skipped)")
    }

    @Test
    fun `the correction keeps the original ask and names every problem`() {
        val original = PromptTemplates.userMessage(profile, taxonomy, gap, catalog)
        val problems = listOf("Step 'x' is not in the curriculum.", "Step 'y' is skipped without a reason.")

        val prompt = PromptTemplates.correction(original, problems)

        assertThat(prompt).startsWith(original)
        assertThat(prompt).contains("Your previous answer had these problems:")
        problems.forEach { assertThat(prompt).contains("- $it") }
        assertThat(prompt.trimEnd()).endsWith("Fix them. Reply with the full corrected JSON object only.")
    }

    /** The lines under [heading], up to the next heading, so a section can be asserted alone. */
    private fun sectionOf(
        prompt: String,
        heading: String,
    ): String {
        val start = prompt.lines().indexOfFirst { it.startsWith(heading) }
        val rest = prompt.lines().drop(start + 1)
        return rest.takeWhile { !it.startsWith("## ") }.joinToString("\n")
    }

    private fun gapStep(id: String): GapStep = GapStep(id, "Your goal targets Kotlin.")

    private companion object {
        /** The schema text the system message promises, repeated here so the two cannot drift. */
        const val EXACT_SHAPE =
            """{"steps":[{"stepId":"string","why":"string","estMinutes":0}],""" +
                """"skipped":[{"stepId":"string","reason":"string"}]}"""

        const val KOTLIN = 124
        const val SPRING = 80

        val taxonomy =
            SkillTaxonomy.of(
                listOf(
                    Skill(id = KOTLIN, name = "Kotlin", parentId = null),
                    Skill(id = SPRING, name = "Spring Boot", parentId = KOTLIN),
                ),
            )

        fun step(
            id: String,
            title: String,
            minutes: Int,
            level: StepLevel,
            targetSkill: Int = KOTLIN,
            prerequisites: List<String> = emptyList(),
        ): LearningStep =
            LearningStep(
                id = id,
                title = title,
                targetSkillId = targetSkill,
                level = level,
                estMinutes = minutes,
                prerequisites = prerequisites,
                resources = listOf(StepResource("Kotlin docs", "https://kotlinlang.org/docs/home.html")),
            )
    }
}
