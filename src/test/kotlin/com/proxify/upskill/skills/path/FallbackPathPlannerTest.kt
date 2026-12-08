package com.proxify.upskill.skills.path

import com.proxify.upskill.skills.catalog.GoalType
import com.proxify.upskill.skills.catalog.LearningStep
import com.proxify.upskill.skills.catalog.Skill
import com.proxify.upskill.skills.catalog.SkillTaxonomy
import com.proxify.upskill.skills.catalog.SkillTaxonomyLoader
import com.proxify.upskill.skills.catalog.StepCatalog
import com.proxify.upskill.skills.catalog.StepCatalogLoader
import com.proxify.upskill.skills.catalog.StepLevel
import com.proxify.upskill.skills.catalog.StepResource
import com.proxify.upskill.skills.gap.GapResult
import com.proxify.upskill.skills.gap.GapStep
import com.proxify.upskill.skills.profile.LearningGoal
import com.proxify.upskill.skills.profile.SkillAssessment
import com.proxify.upskill.skills.profile.SkillProfile
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import tools.jackson.databind.json.JsonMapper
import java.time.Instant
import java.util.UUID

/**
 * Ordering and arithmetic of the deterministic planner, against both a synthetic catalog (where the
 * exact sequence is easy to state) and the shipped one (where only the invariants are).
 */
class FallbackPathPlannerTest {
    private val planner = FallbackPathPlanner()

    private val taxonomy =
        SkillTaxonomy.of(
            listOf(
                Skill(id = 124, name = "Kotlin", parentId = null),
                Skill(id = 80, name = "Spring Boot", parentId = 124),
            ),
        )

    private fun step(
        id: String,
        level: StepLevel,
        estMinutes: Int,
        prerequisites: List<String> = emptyList(),
    ): LearningStep =
        LearningStep(
            id = id,
            title = "Title of $id",
            targetSkillId = 124,
            level = level,
            estMinutes = estMinutes,
            prerequisites = prerequisites,
            resources = listOf(StepResource("Kotlin docs", "https://kotlinlang.org/docs/home.html")),
        )

    private fun profile(minutesPerDay: Int): SkillProfile =
        SkillProfile(
            id = UUID.randomUUID(),
            createdAt = Instant.parse("2025-01-01T00:00:00Z"),
            goal = LearningGoal(GoalType.STACK, "Kotlin backend", listOf(124), minutesPerDay),
            skills = listOf(SkillAssessment(skillId = 124, level = 3, years = 1.0)),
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
            missing = missing.map { GapStep(it, "You have no Kotlin skill at level 3 or above for $it.") },
        )

    @Test
    fun `prerequisites come first even when the catalog lists them later`() {
        // The catalog orders beginner steps before advanced ones, so "capstone" would be scheduled
        // before the advanced step it depends on unless the graph is respected.
        val catalog =
            StepCatalog.of(
                listOf(
                    step("capstone", StepLevel.BEGINNER, 60, prerequisites = listOf("advanced-first", "middle")),
                    step("middle", StepLevel.BEGINNER, 30, prerequisites = listOf("advanced-first")),
                    step("advanced-first", StepLevel.ADVANCED, 45),
                ),
                taxonomy,
            )

        val path = planner.plan(gapOf(missing = listOf("capstone", "middle", "advanced-first")), profile(60), catalog)

        assertThat(path.steps).containsExactly("advanced-first", "middle", "capstone")
    }

    @Test
    fun `equal prerequisites are broken by catalog order`() {
        val catalog =
            StepCatalog.of(
                listOf(
                    step("alpha", StepLevel.BEGINNER, 20),
                    step("beta", StepLevel.BEGINNER, 20),
                    step("zeta", StepLevel.ADVANCED, 20),
                ),
                taxonomy,
            )

        val path = planner.plan(gapOf(missing = listOf("zeta", "beta", "alpha")), profile(60), catalog)

        assertThat(path.steps).containsExactly("alpha", "beta", "zeta")
    }

    @Test
    fun `known and skippable steps are left out of the sequence but listed as skipped`() {
        val catalog =
            StepCatalog.of(
                listOf(
                    step("one", StepLevel.BEGINNER, 20),
                    step("two", StepLevel.BEGINNER, 30),
                    step("three", StepLevel.BEGINNER, 40),
                ),
                taxonomy,
            )

        val gap = gapOf(missing = listOf("two"), known = listOf("one"), skippable = listOf("three"))

        val path = planner.plan(gap, profile(60), catalog)

        assertThat(path.steps).containsExactly("two")
        assertThat(path.totalMinutes).isEqualTo(30)
        assertThat(path.skipped.map { it.stepId }).containsExactly("one", "three")
        assertThat(path.skipped.map { it.reason }).allSatisfy { reason -> assertThat(reason).isNotBlank() }
    }

    @Test
    fun `a known prerequisite does not hold its dependent back`() {
        val catalog =
            StepCatalog.of(
                listOf(
                    step("basics", StepLevel.BEGINNER, 20),
                    step("next", StepLevel.INTERMEDIATE, 30, prerequisites = listOf("basics")),
                ),
                taxonomy,
            )

        val path = planner.plan(gapOf(missing = listOf("next"), known = listOf("basics")), profile(30), catalog)

        assertThat(path.steps).containsExactly("next")
        assertThat(path.totalMinutes).isEqualTo(30)
    }

    @Test
    fun `day estimate rounds a part day up`() {
        val catalog =
            StepCatalog.of(
                listOf(step("one", StepLevel.BEGINNER, 50), step("two", StepLevel.BEGINNER, 30)),
                taxonomy,
            )
        val gap = gapOf(missing = listOf("one", "two"))

        assertThat(planner.plan(gap, profile(80), catalog).estimatedDays).isEqualTo(1)
        assertThat(planner.plan(gap, profile(40), catalog).estimatedDays).isEqualTo(2)
        assertThat(planner.plan(gap, profile(15), catalog).estimatedDays).isEqualTo(6)
    }

    @Test
    fun `an empty gap yields an empty path`() {
        val catalog = StepCatalog.of(listOf(step("one", StepLevel.BEGINNER, 50)), taxonomy)

        val path = planner.plan(gapOf(missing = emptyList(), known = listOf("one")), profile(30), catalog)

        assertThat(path.steps).isEmpty()
        assertThat(path.totalMinutes).isZero()
        assertThat(path.estimatedDays).isZero()
        assertThat(path.source).isEqualTo(PathSource.FALLBACK)
    }

    @Test
    fun `the same input always yields the same path`() {
        val catalog = realCatalog()
        val gap = gapForAllSteps(catalog)
        val profile = profile(45)

        val first = planner.plan(gap, profile, catalog)
        val second = planner.plan(gap, profile, catalog)
        val reordered = planner.plan(gap.reversed(), profile, catalog)

        assertThat(second).isEqualTo(first)
        assertThat(reordered.steps).isEqualTo(first.steps)
    }

    @Test
    fun `the real catalog is ordered so every prerequisite precedes its step`() {
        val catalog = realCatalog()

        val path = planner.plan(gapForAllSteps(catalog), profile(45), catalog)

        assertThat(path.steps).hasSize(catalog.size)
        assertThat(path.source).isEqualTo(PathSource.FALLBACK)
        val positions = path.steps.withIndex().associate { (index, id) -> id to index }
        catalog.steps.forEach { step ->
            step.prerequisites.forEach { prerequisite ->
                assertThat(positions.getValue(prerequisite))
                    .describedAs("$prerequisite must come before ${step.id}")
                    .isLessThan(positions.getValue(step.id))
            }
        }
    }

    @Test
    fun `the real path totals the minutes of its steps`() {
        val catalog = realCatalog()
        val minutesOf = catalog.steps.associate { it.id to it.estMinutes }

        val path = planner.plan(gapForAllSteps(catalog), profile(60), catalog)

        assertThat(path.totalMinutes).isEqualTo(path.steps.sumOf { minutesOf.getValue(it) })
        assertThat(path.estimatedDays)
            .isEqualTo((path.totalMinutes + 60 - 1) / 60)
    }

    /** Same content as this result, but with every list fed to the planner in reverse order. */
    private fun GapResult.reversed(): GapResult =
        GapResult(
            required = required.reversed(),
            known = known.reversed(),
            skippable = skippable.reversed(),
            missing = missing.reversed(),
        )

    private fun gapForAllSteps(catalog: StepCatalog): GapResult =
        GapResult(
            required = catalog.steps.map { GapStep(it.id, REQUIRED_REASON) },
            known = emptyList(),
            skippable = emptyList(),
            missing = catalog.steps.map { GapStep(it.id, "You have no Kotlin skill at level 3 or above.") },
        )

    private fun realCatalog(): StepCatalog {
        val mapper = JsonMapper.builder().build()
        return StepCatalogLoader(mapper, SkillTaxonomyLoader(mapper)).load()
    }

    private companion object {
        const val REQUIRED_REASON = "Your goal targets Kotlin, which this step teaches."
    }
}
