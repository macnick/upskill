package com.proxify.upskill.skills.catalog

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatExceptionOfType
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest

/**
 * Reads the shipped `catalog/skills.json`, so a broken or missing resource fails here.
 */
@SpringBootTest
class SkillTaxonomyLoaderTest(
    @Autowired private val loader: SkillTaxonomyLoader,
) {
    private val taxonomy: SkillTaxonomy by lazy(LazyThreadSafetyMode.NONE) { loader.load() }

    @Test
    fun `loads the real taxonomy file`() {
        assertThat(taxonomy.size).isEqualTo(100)
        assertThat(taxonomy.skills.map { it.id }.distinct()).hasSize(100)
    }

    @Test
    fun `ancestors of Spring Boot include Java`() {
        val springBoot = requireNotNull(taxonomy.byName("Spring Boot"))
        val java = requireNotNull(taxonomy.byName("Java"))
        assertThat(taxonomy.ancestorsOf(springBoot.id)).contains(java.id)
    }

    @Test
    fun `covered by Kotlin includes Android`() {
        val kotlin = requireNotNull(taxonomy.byName("Kotlin"))
        val android = requireNotNull(taxonomy.byName("Android"))
        assertThat(taxonomy.covered(listOf(kotlin.id))).contains(android.id)
    }

    @Test
    fun `descendants of JavaScript include TypeScript`() {
        val javaScript = requireNotNull(taxonomy.byName("JavaScript"))
        val typeScript = requireNotNull(taxonomy.byName("TypeScript"))
        assertThat(taxonomy.descendantsOf(javaScript.id)).contains(typeScript.id)
    }

    @Test
    fun `covering a leaf also covers every broader skill on its path`() {
        val angular = requireNotNull(taxonomy.byName("Angular"))
        assertThat(taxonomy.covered(listOf(angular.id)))
            .contains(
                requireNotNull(taxonomy.byName("TypeScript")).id,
                requireNotNull(taxonomy.byName("JavaScript")).id,
            )
    }

    @Test
    fun `unknown location fails with a clear message`() {
        assertThatExceptionOfType(IllegalArgumentException::class.java)
            .isThrownBy { loader.load("catalog/does-not-exist.json") }
            .withMessageContaining("does-not-exist.json")
    }
}
