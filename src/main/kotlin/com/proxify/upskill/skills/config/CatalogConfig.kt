package com.proxify.upskill.skills.config

import com.proxify.upskill.skills.catalog.GoalLoader
import com.proxify.upskill.skills.catalog.GoalPresetCatalog
import com.proxify.upskill.skills.catalog.SkillTaxonomy
import com.proxify.upskill.skills.catalog.SkillTaxonomyLoader
import com.proxify.upskill.skills.catalog.StepCatalog
import com.proxify.upskill.skills.catalog.StepCatalogLoader
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import java.time.Clock

/**
 * Exposes the read-only catalog as beans and provides a clock the domain can use for timestamps.
 */
@Configuration(proxyBeanMethods = false)
class CatalogConfig {
    @Bean
    fun skillTaxonomy(loader: SkillTaxonomyLoader): SkillTaxonomy = loader.load()

    @Bean
    fun stepCatalog(loader: StepCatalogLoader): StepCatalog = loader.load()

    @Bean
    fun goalPresetCatalog(loader: GoalLoader): GoalPresetCatalog = GoalPresetCatalog(loader.load())

    @Bean
    fun clock(): Clock = Clock.systemUTC()
}
