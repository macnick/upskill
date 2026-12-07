package com.proxify.upskill.skills.catalog

import org.springframework.core.io.ClassPathResource
import org.springframework.stereotype.Component
import tools.jackson.core.type.TypeReference
import tools.jackson.databind.json.JsonMapper

/**
 * Reads the preset goals from the classpath and validates them against the skill taxonomy.
 */
@Component
class GoalLoader(
    private val objectMapper: JsonMapper,
    private val skillTaxonomyLoader: SkillTaxonomyLoader,
) {
    /** Reads and validates the goal presets at [location]. */
    fun load(location: String = DEFAULT_LOCATION): List<GoalPreset> {
        val resource = ClassPathResource(location)
        require(resource.exists()) { "Goal preset resource not found: $location" }

        val goals = resource.inputStream.use { objectMapper.readValue(it, GOALS_TYPE) }
        return validate(goals, skillTaxonomyLoader.load())
    }

    private fun validate(
        goals: List<GoalPreset>,
        taxonomy: SkillTaxonomy,
    ): List<GoalPreset> {
        require(goals.isNotEmpty()) { "Goal preset resource is empty" }
        require(goals.map { it.label }.toSet().size == goals.size) {
            "Duplicate goal labels: ${goals.groupingBy { it.label }.eachCount().filterValues { it > 1 }.keys}"
        }
        goals.forEach { goal ->
            require(goal.label.isNotBlank()) { "Goal with blank label: $goal" }
            require(goal.targetSkillIds.isNotEmpty()) { "Goal '${goal.label}' has no target skills" }
            val unknown = goal.targetSkillIds.filterNot { taxonomy.byId(it) != null }
            require(unknown.isEmpty()) { "Goal '${goal.label}' targets unknown skill ids: $unknown" }
        }
        return goals
    }

    companion object {
        const val DEFAULT_LOCATION = "catalog/goals.json"

        private val GOALS_TYPE = object : TypeReference<List<GoalPreset>>() {}
    }
}
