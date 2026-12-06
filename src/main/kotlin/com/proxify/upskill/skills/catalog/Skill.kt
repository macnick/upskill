package com.proxify.upskill.skills.catalog

import com.fasterxml.jackson.annotation.JsonProperty

/**
 * One node of the skill taxonomy. [parentId] points at the broader skill this one belongs to.
 */
data class Skill(
    val id: Int,
    val name: String,
    @JsonProperty("parent_id")
    val parentId: Int?,
)
