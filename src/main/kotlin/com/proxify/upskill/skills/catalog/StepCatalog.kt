package com.proxify.upskill.skills.catalog

/**
 * Indexed, immutable view over the learning-step catalog.
 *
 * Build through [of] so structural problems surface at load time rather than while planning.
 * Skill references are checked against the [taxonomy] given to [of], so a step can never point
 * at a skill that does not exist.
 */
class StepCatalog private constructor(
    steps: List<LearningStep>,
) {
    /** Steps ordered beginner to advanced, then by id for a stable sequence. */
    val steps: List<LearningStep> = steps.sortedWith(compareBy({ it.level.ordinal }, { it.id }))

    private val byIdMap: Map<String, LearningStep> = steps.associateBy { it.id }

    val size: Int
        get() = steps.size

    fun byId(id: String): LearningStep? = byIdMap[id]

    /** The steps that teach [skillId]. */
    fun targeting(skillId: Int): List<LearningStep> = steps.filter { it.targetSkillId == skillId }

    /**
     * The next steps a learner can start: not yet completed, with every prerequisite already in
     * [completedStepIds].
     */
    fun readyAfter(completedStepIds: Set<String>): List<LearningStep> {
        val known = requireSteps(completedStepIds).map { it.id }.toSet()
        return steps.filter { step -> step.id !in known && step.prerequisites.all { it in known } }
    }

    /** Total estimated minutes of [stepIds]. */
    fun totalMinutes(stepIds: Collection<String>): Int = requireSteps(stepIds).sumOf(LearningStep::estMinutes)

    private fun requireSteps(stepIds: Collection<String>): List<LearningStep> {
        val unknown = stepIds.filterNot { it in byIdMap }
        require(unknown.isEmpty()) { "Unknown step ids: $unknown" }
        return stepIds.map { byIdMap.getValue(it) }
    }

    companion object {
        const val MIN_EST_MINUTES = 5
        const val MAX_EST_MINUTES = 240

        /**
         * Validates [steps] against [taxonomy] and indexes them.
         *
         * Checks unique ids, resolvable prerequisites, a prerequisite-free cycle graph, a sane
         * [estMinutes] range, and that every referenced skill id exists in [taxonomy].
         */
        fun of(
            steps: List<LearningStep>,
            taxonomy: SkillTaxonomy,
        ): StepCatalog {
            require(steps.isNotEmpty()) { "Step catalog is empty" }
            requireUniqueIds(steps)
            steps.forEach { step ->
                require(step.id == step.id.lowercase() && step.id.none(Char::isWhitespace)) {
                    "Step id must be kebab-case: '${step.id}'"
                }
                require(step.title.isNotBlank()) { "Step '${step.id}' has a blank title" }
                require(step.estMinutes in MIN_EST_MINUTES..MAX_EST_MINUTES) {
                    "Step '${step.id}' has estMinutes ${step.estMinutes}, " +
                        "outside $MIN_EST_MINUTES..$MAX_EST_MINUTES"
                }
                require(taxonomy.byId(step.targetSkillId) != null) {
                    "Step '${step.id}' targets unknown skill id ${step.targetSkillId}"
                }
                val unknownEquivalents = step.equivalentSkillIds.filterNot { taxonomy.byId(it) != null }
                require(unknownEquivalents.isEmpty()) {
                    "Step '${step.id}' lists unknown equivalent skill ids: $unknownEquivalents"
                }
                require(step.prerequisites.toSet().size == step.prerequisites.size) {
                    "Step '${step.id}' lists duplicate prerequisites"
                }
            }
            requirePrerequisitesExist(steps)
            requireAcyclic(steps)
            return StepCatalog(steps)
        }

        private fun requireUniqueIds(steps: List<LearningStep>) {
            require(steps.map { it.id }.toSet().size == steps.size) {
                "Duplicate step ids: ${steps.groupingBy { it.id }.eachCount().filterValues { it > 1 }.keys}"
            }
        }

        private fun requirePrerequisitesExist(steps: List<LearningStep>) {
            val ids = steps.mapTo(mutableSetOf()) { it.id }
            steps.forEach { step ->
                val missing = step.prerequisites.filterNot { it in ids }
                require(missing.isEmpty()) { "Step '${step.id}' has unknown prerequisites: $missing" }
            }
        }

        /**
         * Kahn's topological sort: any step left over once nothing more can be discharged is
         * part of a cycle. Diamonds must stay legal, so a shared visited set is not enough.
         */
        private fun requireAcyclic(steps: List<LearningStep>) {
            val indegree = steps.associateTo(mutableMapOf()) { step -> step.id to step.prerequisites.size }
            val dependents =
                steps
                    .flatMap { step -> step.prerequisites.map { it to step.id } }
                    .groupBy({ it.first }, { it.second })

            val queue = ArrayDeque(indegree.filterValues { it == 0 }.keys)
            var resolved = 0
            while (queue.isNotEmpty()) {
                val ready = queue.removeFirst()
                resolved++
                dependents[ready].orEmpty().forEach { dependent ->
                    val remaining = indegree.getValue(dependent) - 1
                    indegree[dependent] = remaining
                    if (remaining == 0) {
                        queue.addLast(dependent)
                    }
                }
            }

            require(resolved == steps.size) {
                val inCycle = indegree.filterValues { it > 0 }.keys.sorted()
                "Cycle in step prerequisites involving: $inCycle"
            }
        }
    }
}
