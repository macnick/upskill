package com.proxify.upskill.skills.catalog

import org.springframework.core.io.ClassPathResource
import org.springframework.stereotype.Component
import tools.jackson.core.type.TypeReference
import tools.jackson.databind.json.JsonMapper

/**
 * Reads the learning-step catalog from the classpath and validates it against the skill taxonomy.
 */
@Component
class StepCatalogLoader(
    private val objectMapper: JsonMapper,
    private val skillTaxonomyLoader: SkillTaxonomyLoader,
) {
    /** Reads, validates and indexes the step catalog at [location]. */
    fun load(location: String = DEFAULT_LOCATION): StepCatalog {
        val resource = ClassPathResource(location)
        require(resource.exists()) { "Step catalog resource not found: $location" }

        val steps = resource.inputStream.use { objectMapper.readValue(it, STEPS_TYPE) }
        return StepCatalog.of(steps, skillTaxonomyLoader.load())
    }

    companion object {
        const val DEFAULT_LOCATION = "catalog/steps.json"

        private val STEPS_TYPE = object : TypeReference<List<LearningStep>>() {}
    }
}
