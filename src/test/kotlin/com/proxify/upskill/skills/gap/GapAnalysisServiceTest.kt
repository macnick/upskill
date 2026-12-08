package com.proxify.upskill.skills.gap

import com.proxify.upskill.skills.catalog.GoalType
import com.proxify.upskill.skills.catalog.SkillTaxonomy
import com.proxify.upskill.skills.catalog.StepCatalog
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
 * Gap analysis against the shipped catalog and taxonomy, so the expected outcomes are the ones the
 * real `catalog/steps.json` produces.
 */
@SpringBootTest
class GapAnalysisServiceTest(
    @Autowired private val taxonomy: SkillTaxonomy,
    @Autowired private val catalog: StepCatalog,
) {
    private val service = GapAnalysisService(taxonomy, catalog)

    @Test
    fun `a Python 4 developer skips the collection steps without knowing Kotlin`() {
        val result = service.analyse(profile(assessments = listOf(assessment(PYTHON, 4))))

        val skippableIds = result.skippable.map { it.stepId }.toSet()
        assertThat(skippableIds).contains(COLLECTIONS_BASICS, COLLECTION_OPERATORS)
        assertThat(result.known.map { it.stepId }).doesNotContain(COLLECTIONS_BASICS, COLLECTION_OPERATORS)
        assertThat(result.missing.map { it.stepId }).doesNotContain(COLLECTIONS_BASICS, COLLECTION_OPERATORS)
    }

    @Test
    fun `the skip reason names the Python rating that caused it`() {
        val result = service.analyse(profile(assessments = listOf(assessment(PYTHON, 4))))

        assertThat(result.skippable.first { it.stepId == COLLECTIONS_BASICS }.reason)
            .contains("Python")
            .contains("4/5")
    }

    @Test
    fun `a Spring Boot 4 developer has Java covered and every Spring Boot step known`() {
        val mastered = service.masteredIds(profile(assessments = listOf(assessment(SPRING_BOOT, 4))))

        assertThat(mastered).contains(SPRING_BOOT, JAVA)
        assertThat(taxonomy.ancestorsOf(SPRING_BOOT)).contains(JAVA)

        val result = service.analyse(profile(assessments = listOf(assessment(SPRING_BOOT, 4))))
        assertThat(result.known.map { it.stepId })
            .containsExactlyInAnyOrderElementsOf(catalog.targeting(SPRING_BOOT).map { it.id })
    }

    @Test
    fun `a Kotlin 4 rating makes every Kotlin-targeted step known`() {
        val result = service.analyse(profile(assessments = listOf(assessment(KOTLIN, 4))))

        assertThat(result.known.map { it.stepId })
            .containsExactlyInAnyOrderElementsOf(catalog.targeting(KOTLIN).map { it.id })
        assertThat(result.known).isNotEmpty
    }

    @Test
    fun `a level 2 rating counts as nothing`() {
        val result = service.analyse(profile(assessments = listOf(assessment(KOTLIN, 2))))

        assertThat(result.known).isEmpty()
        assertThat(result.skippable).isEmpty()
        assertThat(result.missing.map { it.stepId }.toSet())
            .isEqualTo(result.required.map { it.stepId }.toSet())
    }

    @Test
    fun `the reason for a low rating says it is below the mastered level`() {
        val result = service.analyse(profile(assessments = listOf(assessment(KOTLIN, 2))))

        assertThat(result.missing.first { it.stepId == COLLECTIONS_BASICS }.reason)
            .contains("Kotlin")
            .contains("below level ${MasteredSkills.MIN_MASTERED_LEVEL}")
    }

    /**
     * A profile can never hold zero skills - [SkillProfile] requires at least one - so the empty
     * case is represented by the weakest profile the type allows: one sub-threshold rating, which
     * leaves nothing mastered and therefore everything missing.
     */
    @Test
    fun `a profile with nothing at level 3 or above has every required step missing`() {
        val result = service.analyse(profile(assessments = listOf(assessment(KOTLIN, 1))))

        assertThat(result.known).isEmpty()
        assertThat(result.skippable).isEmpty()
        assertThat(result.missing.map { it.stepId })
            .containsExactlyInAnyOrderElementsOf(result.required.map { it.stepId })
    }

    @Test
    fun `every reason is non-blank and names at least one skill`() {
        val result =
            service.analyse(
                profile(
                    assessments =
                        listOf(
                            assessment(PYTHON, 4),
                            assessment(SPRING_BOOT, 5),
                            assessment(KOTLIN, 2),
                        ),
                ),
            )

        val allReasons = (result.required + result.known + result.skippable + result.missing).map { it.reason }
        assertThat(allReasons).isNotEmpty
        assertThat(allReasons).allSatisfy { reason -> assertThat(reason).isNotBlank }

        val skillNames = taxonomy.skills.map { it.name }
        (result.known + result.skippable + result.missing).forEach { item ->
            assertThat(skillNames.any(item.reason::contains))
                .describedAs("reason for ${item.stepId} names a skill: ${item.reason}")
                .isTrue()
        }
    }

    @Test
    fun `known skippable and missing partition the required steps`() {
        val result = service.analyse(profile(assessments = listOf(assessment(JAVA, 4), assessment(TYPESCRIPT, 3))))

        assertThat(result.known.size + result.skippable.size + result.missing.size).isEqualTo(result.required.size)
        assertThat(result.known.map { it.stepId }).doesNotContainAnyElementsOf(result.missing.map { it.stepId })
        assertThat(result.skippable.map { it.stepId }).doesNotContainAnyElementsOf(result.missing.map { it.stepId })
        assertThat(result.known.map { it.stepId }).doesNotContainAnyElementsOf(result.skippable.map { it.stepId })
        assertThat(result.required.map { it.stepId }.toSet())
            .isEqualTo((result.known + result.skippable + result.missing).map { it.stepId }.toSet())
    }

    @Test
    fun `a goal asks for its own skills and every narrower skill`() {
        val goalSkills =
            service.goalSkillIds(
                profile(
                    targetSkillIds = listOf(KOTLIN, SPRING_BOOT),
                    assessments = listOf(assessment(KOTLIN, 4)),
                ),
            )

        assertThat(goalSkills).contains(KOTLIN, SPRING_BOOT)

        val narrower =
            service.goalSkillIds(
                profile(
                    targetSkillIds = listOf(JAVASCRIPT),
                    assessments = listOf(assessment(KOTLIN, 4)),
                ),
            )

        assertThat(narrower).contains(JAVASCRIPT, TYPESCRIPT)
        assertThat(narrower).doesNotContain(KOTLIN)
    }

    private fun profile(
        targetSkillIds: List<Int> = listOf(KOTLIN, SPRING_BOOT),
        assessments: List<SkillAssessment>,
    ): SkillProfile =
        SkillProfile(
            id = UUID.randomUUID(),
            createdAt = INSTANT,
            goal = LearningGoal(GoalType.STACK, "Kotlin + Spring Boot backend", targetSkillIds, 45),
            skills = assessments,
        )

    private fun assessment(
        skillId: Int,
        level: Int,
    ): SkillAssessment = SkillAssessment(skillId = skillId, level = level, years = 2.0)

    private companion object {
        private val INSTANT: Instant = Instant.parse("2025-01-01T00:00:00Z")

        private const val KOTLIN = 124
        private const val SPRING_BOOT = 80
        private const val JAVA = 56
        private const val PYTHON = 75
        private const val TYPESCRIPT = 26
        private const val JAVASCRIPT = 7
        private const val COLLECTIONS_BASICS = "kotlin-collections-basics"
        private const val COLLECTION_OPERATORS = "kotlin-collection-operators"
    }
}
