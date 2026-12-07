package com.proxify.upskill.skills.catalog

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatExceptionOfType
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest

/**
 * Reads the shipped `catalog/steps.json` against the shipped taxonomy.
 */
@SpringBootTest
class StepCatalogLoaderTest(
    @Autowired private val loader: StepCatalogLoader,
) {
    private val catalog: StepCatalog by lazy(LazyThreadSafetyMode.NONE) { loader.load() }

    @Test
    fun `loads the real step catalog`() {
        assertThat(catalog.size).isBetween(35, 45)
        assertThat(catalog.steps.map { it.id }.distinct()).hasSize(catalog.size)
    }

    @Test
    fun `every step has at least one resource with a secure url and sane estimates`() {
        catalog.steps.forEach { step ->
            assertThat(step.resources).describedAs("resources of ${step.id}").isNotEmpty()
            assertThat(step.resources.map { it.url }).allSatisfy { url ->
                assertThat(url).startsWith("https://")
            }
            assertThat(step.estMinutes).isBetween(StepCatalog.MIN_EST_MINUTES, StepCatalog.MAX_EST_MINUTES)
        }
    }

    @Test
    fun `the catalog covers both Kotlin and Spring Boot and starts somewhere`() {
        assertThat(catalog.targeting(KOTLIN).map { it.id }).isNotEmpty()
        assertThat(catalog.targeting(SPRING_BOOT).map { it.id }).isNotEmpty()
        assertThat(catalog.readyAfter(emptySet())).isNotEmpty()
    }

    @Test
    fun `the null safety step can be skipped from another language`() {
        val nullSafety = requireNotNull(catalog.byId(NULL_SAFETY_STEP))
        assertThat(nullSafety.equivalentSkillIds).contains(TYPE_SCRIPT)
    }

    @Test
    fun `the whole catalog can be walked to the end`() {
        val completed = mutableSetOf<String>()
        var rounds = 0
        while (rounds < catalog.size) {
            val next = catalog.readyAfter(completed)
            if (next.isEmpty()) {
                break
            }
            completed += next.map { it.id }
            rounds++
        }
        assertThat(completed).containsExactlyInAnyOrderElementsOf(catalog.steps.map { it.id })
    }

    @Test
    fun `completed steps are never offered again`() {
        val ready = catalog.readyAfter(emptySet())
        assertThat(catalog.readyAfter(ready.map { it.id }.toSet())).doesNotContainAnyElementsOf(ready)
    }

    @Test
    fun `unknown location fails with a clear message`() {
        assertThatExceptionOfType(IllegalArgumentException::class.java)
            .isThrownBy { loader.load("catalog/nope-steps.json") }
            .withMessageContaining("nope-steps.json")
    }

    private companion object {
        const val KOTLIN = 124
        const val SPRING_BOOT = 80
        const val TYPE_SCRIPT = 26
        const val NULL_SAFETY_STEP = "kotlin-null-safety"
    }
}
