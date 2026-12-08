package com.proxify.upskill.skills.path

import com.proxify.upskill.skills.catalog.LearningStep
import com.proxify.upskill.skills.catalog.StepCatalog
import com.proxify.upskill.skills.gap.GapResult
import com.proxify.upskill.skills.gap.GapStep
import com.proxify.upskill.skills.profile.SkillProfile
import org.springframework.stereotype.Component
import java.util.Comparator
import java.util.PriorityQueue

/**
 * Orders the missing steps into a sequence a learner can actually follow.
 *
 * "Fallback" because it needs no model: the filter is the gap analysis, the order is the
 * prerequisite graph, and the cost is the catalog's own minute estimates. That makes it a useful
 * answer at any hour and a fair baseline to compare a model-planned path against.
 *
 * [plan] is pure - the same gap result, profile and catalog produce an equal [LearningPath] - so it
 * is directly testable and safe to call per request.
 */
@Component
class FallbackPathPlanner {
    /**
     * Builds the path for [gap] at the pace [profile] commits to.
     *
     * Only `missing` steps are scheduled. A prerequisite constrains the order only when it is
     * itself missing: a step the learner knows, one the catalog lets them skip, and one the goal
     * never asked for all count as satisfied. Keeping only missing-to-missing edges cannot create a
     * cycle, so the sort always terminates.
     */
    fun plan(
        gap: GapResult,
        profile: SkillProfile,
        catalog: StepCatalog,
    ): LearningPath {
        val position = catalog.steps.withIndex().associate { (index, step) -> step.id to index }
        val missing = gap.missing.distinctBy(GapStep::stepId).map { stepOrThrow(catalog, it.stepId) }
        val missingIds = missing.map(LearningStep::id).toSet()
        val totalMinutes = missing.sumOf(LearningStep::estMinutes)

        return LearningPath(
            steps = topologicalOrder(missing, missingIds, position),
            totalMinutes = totalMinutes,
            estimatedDays = daysNeeded(totalMinutes, profile.goal.minutesPerDay),
            source = PathSource.FALLBACK,
            skipped = skippedSteps(gap, position),
        )
    }

    /**
     * Kahn's algorithm over the missing steps, with the ready set held in a priority queue keyed on
     * catalog position.
     *
     * Catalog positions are unique, so there is never a genuine tie and the result is fixed rather
     * than dependent on set iteration order: among equally eligible steps, the one that comes first
     * in the catalog (beginner before advanced, then by id) goes first.
     */
    private fun topologicalOrder(
        missing: List<LearningStep>,
        missingIds: Set<String>,
        position: Map<String, Int>,
    ): List<String> {
        val unmet = missing.associate { it.id to it.prerequisites.filterTo(mutableSetOf(), missingIds::contains) }
        val dependents = missing.associate { it.id to mutableListOf<String>() }
        unmet.forEach { (id, prerequisites) -> prerequisites.forEach { dependents.getValue(it).add(id) } }

        val byCatalogOrder: Comparator<String> = Comparator.comparingInt { id: String -> position.getValue(id) }
        val ready = PriorityQueue(byCatalogOrder)
        unmet.forEach { (id, prerequisites) -> if (prerequisites.isEmpty()) ready.add(id) }

        val ordered = ArrayList<String>(missing.size)
        while (ready.isNotEmpty()) {
            val next = ready.poll()
            ordered.add(next)
            dependents.getValue(next).forEach { dependent ->
                unmet.getValue(dependent).remove(next)
                if (unmet.getValue(dependent).isEmpty()) {
                    ready.add(dependent)
                }
            }
        }

        check(ordered.size == missing.size) { "Steps could not be ordered into a path: $ordered" }
        return ordered
    }

    private fun stepOrThrow(
        catalog: StepCatalog,
        id: String,
    ): LearningStep = checkNotNull(catalog.byId(id)) { "Gap analysis referenced unknown step '$id'" }

    /**
     * Steps the learner does not have to do, in catalog order, keeping the reasons the gap analysis
     * produced so a UI can explain each skip without rejoining with the catalog.
     */
    private fun skippedSteps(
        gap: GapResult,
        position: Map<String, Int>,
    ): List<GapStep> = (gap.known + gap.skippable).sortedBy { position.getValue(it.stepId) }

    /**
     * Whole days at [minutesPerDay], rounded up so a part-day still counts as a day.
     *
     * Integer ceil division: adding `minutesPerDay - 1` before dividing pushes any remainder into
     * the next whole day. [minutesPerDay] is constrained to 5..480 by [LearningGoal], so it is
     * never zero.
     */
    private fun daysNeeded(
        totalMinutes: Int,
        minutesPerDay: Int,
    ): Int = (totalMinutes + minutesPerDay - 1) / minutesPerDay
}
