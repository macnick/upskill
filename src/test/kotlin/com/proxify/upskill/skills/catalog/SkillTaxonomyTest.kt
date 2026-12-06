package com.proxify.upskill.skills.catalog

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatExceptionOfType
import org.junit.jupiter.api.Test

class SkillTaxonomyTest {
    private val taxonomy =
        SkillTaxonomy.of(
            listOf(
                Skill(id = 1, name = "Languages", parentId = null),
                Skill(id = 2, name = "JavaScript", parentId = 1),
                Skill(id = 3, name = "TypeScript", parentId = 2),
                Skill(id = 4, name = "Angular", parentId = 3),
                Skill(id = 5, name = "Databases", parentId = null),
                Skill(id = 6, name = "PostgreSQL", parentId = 5),
            ),
        )

    @Test
    fun `byId returns the skill and byName ignores case`() {
        assertThat(taxonomy.byId(3)?.name).isEqualTo("TypeScript")
        assertThat(taxonomy.byName("typescript")?.id).isEqualTo(3)
        assertThat(taxonomy.byName("PostgreSQL")?.id).isEqualTo(6)
        assertThat(taxonomy.byName("Kotlin")).isNull()
    }

    @Test
    fun `ancestorsOf walks up to the root`() {
        assertThat(taxonomy.ancestorsOf(4)).containsExactlyInAnyOrder(3, 2, 1)
        assertThat(taxonomy.ancestorsOf(1)).isEmpty()
    }

    @Test
    fun `descendantsOf walks down to the leaves`() {
        assertThat(taxonomy.descendantsOf(2)).containsExactlyInAnyOrder(3, 4)
        assertThat(taxonomy.descendantsOf(4)).isEmpty()
    }

    @Test
    fun `covered adds ancestors but never siblings or descendants`() {
        assertThat(taxonomy.covered(listOf(4))).containsExactlyInAnyOrder(1, 2, 3, 4)
        assertThat(taxonomy.covered(listOf(1))).containsExactly(1)
        assertThat(taxonomy.covered(listOf(3, 6))).containsExactlyInAnyOrder(1, 2, 3, 5, 6)
        assertThat(taxonomy.covered(emptyList())).isEmpty()
    }

    @Test
    fun `queries and covered reject unknown ids`() {
        assertThatExceptionOfType(IllegalArgumentException::class.java)
            .isThrownBy { taxonomy.ancestorsOf(999) }
            .withMessageContaining("999")
        assertThatExceptionOfType(IllegalArgumentException::class.java)
            .isThrownBy { taxonomy.descendantsOf(999) }
        assertThatExceptionOfType(IllegalArgumentException::class.java)
            .isThrownBy { taxonomy.covered(listOf(3, 999)) }
    }

    @Test
    fun `duplicate ids fail validation`() {
        val skills = listOf(Skill(1, "A", null), Skill(1, "B", null))
        assertThatExceptionOfType(IllegalArgumentException::class.java)
            .isThrownBy { SkillTaxonomy.of(skills) }
            .withMessageContaining("Duplicate")
    }

    @Test
    fun `unknown parent fails validation`() {
        val skills = listOf(Skill(1, "A", null), Skill(2, "B", parentId = 404))
        assertThatExceptionOfType(IllegalArgumentException::class.java)
            .isThrownBy { SkillTaxonomy.of(skills) }
            .withMessageContaining("404")
    }

    @Test
    fun `cycle fails validation`() {
        val skills = listOf(Skill(1, "A", parentId = 2), Skill(2, "B", parentId = 1))
        assertThatExceptionOfType(IllegalArgumentException::class.java)
            .isThrownBy { SkillTaxonomy.of(skills) }
            .withMessageContaining("Cycle")
    }

    @Test
    fun `self referencing skill fails validation`() {
        assertThatExceptionOfType(IllegalArgumentException::class.java)
            .isThrownBy { SkillTaxonomy.of(listOf(Skill(1, "A", parentId = 1))) }
    }

    @Test
    fun `empty taxonomy is valid`() {
        assertThat(SkillTaxonomy.of(emptyList()).size).isZero()
    }
}
