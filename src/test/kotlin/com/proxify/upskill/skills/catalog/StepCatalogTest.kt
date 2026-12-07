package com.proxify.upskill.skills.catalog

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatExceptionOfType
import org.junit.jupiter.api.Test

class StepCatalogTest {
    private val taxonomy =
        SkillTaxonomy.of(
            listOf(
                Skill(id = 110, name = "Android", parentId = null),
                Skill(id = 124, name = "Kotlin", parentId = 110),
                Skill(id = 56, name = "Java", parentId = null),
                Skill(id = 80, name = "Spring Boot", parentId = 56),
            ),
        )

    private fun step(
        id: String,
        level: StepLevel = StepLevel.BEGINNER,
        estMinutes: Int = 60,
        prerequisites: List<String> = emptyList(),
        targetSkillId: Int = 124,
        equivalentSkillIds: List<Int> = emptyList(),
    ) = LearningStep(
        id = id,
        title = "Title of $id",
        targetSkillId = targetSkillId,
        level = level,
        estMinutes = estMinutes,
        prerequisites = prerequisites,
        resources = listOf(StepResource("Kotlin docs", "https://kotlinlang.org/docs/home.html")),
        equivalentSkillIds = equivalentSkillIds,
    )

    private fun catalogOf(vararg steps: LearningStep) = StepCatalog.of(steps.toList(), taxonomy)

    @Test
    fun `empty catalog is rejected`() {
        assertThatExceptionOfType(IllegalArgumentException::class.java)
            .isThrownBy { StepCatalog.of(emptyList(), taxonomy) }
    }

    @Test
    fun `duplicate step ids are rejected`() {
        assertThatExceptionOfType(IllegalArgumentException::class.java)
            .isThrownBy { catalogOf(step("a"), step("a")) }
            .withMessageContaining("Duplicate step ids")
    }

    @Test
    fun `unknown prerequisite is rejected`() {
        assertThatExceptionOfType(IllegalArgumentException::class.java)
            .isThrownBy { catalogOf(step("a", prerequisites = listOf("nope"))) }
            .withMessageContaining("nope")
    }

    @Test
    fun `prerequisite cycle is rejected`() {
        assertThatExceptionOfType(IllegalArgumentException::class.java)
            .isThrownBy {
                catalogOf(
                    step("a", prerequisites = listOf("b")),
                    step("b", prerequisites = listOf("c")),
                    step("c", prerequisites = listOf("a")),
                )
            }.withMessageContaining("Cycle")
    }

    @Test
    fun `self prerequisite is rejected`() {
        assertThatExceptionOfType(IllegalArgumentException::class.java)
            .isThrownBy { catalogOf(step("a", prerequisites = listOf("a"))) }
    }

    @Test
    fun `diamond prerequisites are legal`() {
        val catalog =
            catalogOf(
                step("root"),
                step("left", prerequisites = listOf("root")),
                step("right", prerequisites = listOf("root")),
                step("join", prerequisites = listOf("left", "right")),
            )
        assertThat(catalog.size).isEqualTo(4)
    }

    @Test
    fun `duplicate prerequisites are rejected`() {
        assertThatExceptionOfType(IllegalArgumentException::class.java)
            .isThrownBy {
                catalogOf(step("a", prerequisites = listOf("b", "b")), step("b"))
            }.withMessageContaining("duplicate prerequisites")
    }

    @Test
    fun `estMinutes outside the allowed range is rejected`() {
        assertThatExceptionOfType(IllegalArgumentException::class.java)
            .isThrownBy { catalogOf(step("too-short", estMinutes = 4)) }
            .withMessageContaining("estMinutes")
        assertThatExceptionOfType(IllegalArgumentException::class.java)
            .isThrownBy { catalogOf(step("too-long", estMinutes = 241)) }
    }

    @Test
    fun `estMinutes at both bounds is accepted`() {
        val catalog =
            catalogOf(
                step("min", estMinutes = StepCatalog.MIN_EST_MINUTES),
                step("max", estMinutes = StepCatalog.MAX_EST_MINUTES),
            )
        assertThat(catalog.size).isEqualTo(2)
    }

    @Test
    fun `unknown target skill id is rejected`() {
        assertThatExceptionOfType(IllegalArgumentException::class.java)
            .isThrownBy { catalogOf(step("a", targetSkillId = 9999)) }
            .withMessageContaining("9999")
    }

    @Test
    fun `unknown equivalent skill id is rejected`() {
        assertThatExceptionOfType(IllegalArgumentException::class.java)
            .isThrownBy { catalogOf(step("a", equivalentSkillIds = listOf(9999))) }
            .withMessageContaining("9999")
    }

    @Test
    fun `known equivalent skill ids are accepted`() {
        val catalog = catalogOf(step("a", equivalentSkillIds = listOf(56, 80)))
        assertThat(catalog.byId("a")?.equivalentSkillIds).containsExactlyInAnyOrder(56, 80)
    }

    @Test
    fun `non kebab-case id is rejected`() {
        assertThatExceptionOfType(IllegalArgumentException::class.java)
            .isThrownBy { catalogOf(step("Kotlin Basics")) }
            .withMessageContaining("kebab-case")
    }

    @Test
    fun `blank title is rejected`() {
        assertThatExceptionOfType(IllegalArgumentException::class.java)
            .isThrownBy {
                StepCatalog.of(
                    listOf(
                        LearningStep(
                            id = "a",
                            title = " ",
                            targetSkillId = 124,
                            level = StepLevel.BEGINNER,
                            estMinutes = 30,
                        ),
                    ),
                    taxonomy,
                )
            }.withMessageContaining("blank title")
    }

    @Test
    fun `steps are ordered beginner to advanced`() {
        val catalog =
            catalogOf(
                step("adv", StepLevel.ADVANCED),
                step("beg", StepLevel.BEGINNER),
                step("mid", StepLevel.INTERMEDIATE),
            )
        assertThat(catalog.steps.map { it.id }).containsExactly("beg", "mid", "adv")
    }

    @Test
    fun `targeting returns the steps for a skill`() {
        val catalog =
            catalogOf(
                step("kotlin-one", targetSkillId = 124),
                step("spring-one", targetSkillId = 80),
            )
        assertThat(catalog.targeting(80).map { it.id }).containsExactly("spring-one")
        assertThat(catalog.targeting(56)).isEmpty()
    }

    @Test
    fun `readyAfter unlocks steps whose prerequisites are complete`() {
        val catalog =
            catalogOf(
                step("root"),
                step("next", prerequisites = listOf("root")),
                step("later", prerequisites = listOf("next")),
            )
        assertThat(catalog.readyAfter(emptySet()).map { it.id }).containsExactly("root")
        assertThat(catalog.readyAfter(setOf("root")).map { it.id }).containsExactly("next")
    }

    @Test
    fun `readyAfter rejects unknown completed ids`() {
        val catalog = catalogOf(step("root"))
        assertThatExceptionOfType(IllegalArgumentException::class.java)
            .isThrownBy { catalog.readyAfter(setOf("ghost")) }
    }

    @Test
    fun `totalMinutes sums the given steps`() {
        val catalog =
            catalogOf(
                step("a", estMinutes = 30),
                step("b", estMinutes = 45),
            )
        assertThat(catalog.totalMinutes(listOf("a", "b"))).isEqualTo(75)
        assertThat(catalog.totalMinutes(emptyList())).isZero()
    }
}
