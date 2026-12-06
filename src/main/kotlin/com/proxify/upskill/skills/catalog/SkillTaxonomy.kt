package com.proxify.upskill.skills.catalog

/**
 * Indexed, immutable view over a skill taxonomy tree.
 *
 * Build instances through [of] so the structural checks run once at construction time
 * instead of on every query.
 */
class SkillTaxonomy private constructor(
    skills: List<Skill>,
) {
    val skills: List<Skill> = skills.sortedBy { it.id }

    private val byIdMap: Map<Int, Skill> = skills.associateBy { it.id }

    /** Tree edges as child id to parent id. */
    private val parentOfChild: Map<Int, Int> =
        skills
            .mapNotNull { skill -> skill.parentId?.let { skill.id to it } }
            .toMap()

    private val childIdsByParentId: Map<Int, List<Int>> =
        parentOfChild
            .entries
            .groupBy({ it.value }, { it.key })
            .mapValues { entry -> entry.value.sorted() }

    val size: Int
        get() = skills.size

    fun byId(id: Int): Skill? = byIdMap[id]

    /** Case-insensitive lookup by display name. */
    fun byName(name: String): Skill? = byIdMap.values.firstOrNull { it.name.equals(name, ignoreCase = true) }

    /** Broader skills reachable from [id], excluding [id] itself. */
    fun ancestorsOf(id: Int): Set<Int> {
        requireKnown(id)
        return collect(id) { listOfNotNull(parentOfChild[it]) }
    }

    /** Narrower skills below [id], excluding [id] itself. */
    fun descendantsOf(id: Int): Set<Int> {
        requireKnown(id)
        return collect(id) { childIdsByParentId[it].orEmpty() }
    }

    /**
     * The given skills plus all of their ancestors: knowing a narrower skill implies the
     * broader one, never the reverse.
     */
    fun covered(skillIds: Collection<Int>): Set<Int> {
        skillIds.forEach { requireKnown(it) }
        return skillIds.toSet() + skillIds.flatMap { ancestorsOf(it) }
    }

    private fun requireKnown(id: Int) {
        require(id in byIdMap) { "Unknown skill id: $id" }
    }

    private fun collect(
        startId: Int,
        step: (Int) -> List<Int>,
    ): Set<Int> {
        val visited = mutableSetOf<Int>()
        val queue = ArrayDeque<Int>()
        queue.addLast(startId)
        while (queue.isNotEmpty()) {
            step(queue.removeFirst()).forEach { candidate ->
                if (visited.add(candidate)) {
                    queue.addLast(candidate)
                }
            }
        }
        return visited
    }

    companion object {
        /** Validates [skills] as a forest and indexes it. */
        fun of(skills: List<Skill>): SkillTaxonomy {
            require(skills.map { it.id }.toSet().size == skills.size) {
                "Duplicate skill ids: ${duplicatesIn(skills)}"
            }

            val ids = skills.mapTo(mutableSetOf()) { it.id }
            skills.forEach { skill ->
                require(skill.parentId == null || skill.parentId in ids) {
                    "Skill ${skill.id} ('${skill.name}') has unknown parent_id ${skill.parentId}"
                }
            }

            requireAcyclic(skills)
            return SkillTaxonomy(skills)
        }

        private fun duplicatesIn(skills: List<Skill>): Set<Int> =
            skills
                .groupingBy { it.id }
                .eachCount()
                .filterValues { it > 1 }
                .keys

        private fun requireAcyclic(skills: List<Skill>) {
            val parents = skills.mapNotNull { skill -> skill.parentId?.let { skill.id to it } }.toMap()
            val provenAcyclic = mutableSetOf<Int>()
            skills.forEach { skill ->
                val path = linkedSetOf<Int>()
                var cursor: Int? = skill.id
                while (cursor != null && cursor !in provenAcyclic) {
                    require(cursor !in path) {
                        "Cycle in skill taxonomy: ${(path + cursor).joinToString(" -> ")}"
                    }
                    path += cursor
                    cursor = parents[cursor]
                }
                provenAcyclic += path
            }
        }
    }
}
