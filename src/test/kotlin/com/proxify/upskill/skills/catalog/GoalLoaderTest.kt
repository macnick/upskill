package com.proxify.upskill.skills.catalog

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatExceptionOfType
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest

/**
 * Reads the shipped `catalog/goals.json` against the shipped taxonomy.
 */
@SpringBootTest
class GoalLoaderTest(
    @Autowired private val loader: GoalLoader,
) {
    private val goals: List<GoalPreset> by lazy(LazyThreadSafetyMode.NONE) { loader.load() }

    @Test
    fun `loads the real goal presets`() {
        assertThat(goals).hasSizeGreaterThanOrEqualTo(4)
        assertThat(goals.map { it.label }.distinct()).hasSize(goals.size)
    }

    @Test
    fun `every goal targets at least one known skill`() {
        goals.forEach { goal ->
            assertThat(goal.targetSkillIds).describedAs("targets of ${goal.label}").isNotEmpty()
        }
        assertThat(goals.map { it.type }).contains(GoalType.STACK, GoalType.ROLE, GoalType.PROJECT)
    }

    @Test
    fun `the Kotlin plus Spring Boot stack goal exists`() {
        val stack = goals.single { it.type == GoalType.STACK && it.targetSkillIds.containsAll(listOf(124, 80)) }
        assertThat(stack.label).containsIgnoringCase("Kotlin")
    }

    @Test
    fun `unknown location fails with a clear message`() {
        assertThatExceptionOfType(IllegalArgumentException::class.java)
            .isThrownBy { loader.load("catalog/nope-goals.json") }
            .withMessageContaining("nope-goals.json")
    }
}
