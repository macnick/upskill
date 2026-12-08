package com.proxify.upskill.skills.profile.api

import com.proxify.upskill.skills.catalog.GoalPresetCatalog
import com.proxify.upskill.skills.catalog.SkillTaxonomy
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

/**
 * Read-only endpoints that feed the profile form: the searchable skill taxonomy and the goal presets.
 */
@RestController
@RequestMapping("/api")
class CatalogLookupController(
    private val taxonomy: SkillTaxonomy,
    private val goals: GoalPresetCatalog,
) {
    @GetMapping("/skills")
    fun skills(
        @RequestParam(name = "q", required = false, defaultValue = "") query: String,
    ): List<SkillLookupResponse> =
        taxonomy.skills
            .filter { query.isBlank() || it.name.contains(query, ignoreCase = true) }
            .map { SkillLookupResponse(id = it.id, name = it.name, parentId = it.parentId) }

    @GetMapping("/goals")
    fun goals(): List<GoalOptionResponse> =
        goals.presets.map {
            GoalOptionResponse(label = it.label, type = it.type.name, targetSkillIds = it.targetSkillIds)
        }
}
