package com.proxify.upskill.skills.catalog

import org.springframework.core.io.ClassPathResource
import org.springframework.stereotype.Component
import tools.jackson.core.type.TypeReference
import tools.jackson.databind.json.JsonMapper

/**
 * Reads the bundled skill taxonomy from the classpath and validates it.
 */
@Component
class SkillTaxonomyLoader(
    private val objectMapper: JsonMapper,
) {
    /** Reads and indexes the taxonomy at [location]. */
    fun load(location: String = DEFAULT_LOCATION): SkillTaxonomy {
        val resource = ClassPathResource(location)
        require(resource.exists()) { "Skill taxonomy resource not found: $location" }

        val skills = resource.inputStream.use { objectMapper.readValue(it, SKILLS_TYPE) }
        require(skills.isNotEmpty()) { "Skill taxonomy resource is empty: $location" }
        return SkillTaxonomy.of(skills)
    }

    companion object {
        const val DEFAULT_LOCATION = "catalog/skills.json"

        private val SKILLS_TYPE = object : TypeReference<List<Skill>>() {}
    }
}
