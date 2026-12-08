package com.proxify.upskill.skills.catalog

/**
 * Loaded goal presets, wrapped so the web layer can inject one bean instead of a raw collection.
 */
data class GoalPresetCatalog(
    val presets: List<GoalPreset>,
)
