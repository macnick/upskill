package com.proxify.upskill.skills.path

import java.util.PriorityQueue

/**
 * Kahn's topological sort shared by both planners, with the tie-break supplied by the caller.
 *
 * A prerequisite constrains the order only when it is itself in [ids]: a step the learner knows,
 * one the catalog lets them skip, and one the goal never asked for all count as satisfied. That
 * restriction is also what makes the sort terminate - removing nodes cannot introduce an edge back
 * into a graph that was acyclic.
 *
 * Among the steps that are ready at any moment, the one with the smallest [desired] position is
 * emitted. The deterministic planner passes catalog positions, which reproduces "beginner before
 * advanced, then by id"; the AI planner passes the model's own positions, which keeps its order
 * wherever the graph allows it and quietly pushes a step later when a dependency forbids it.
 */
internal object PathOrder {
    /** Topological order of [ids], preferring lower [desired] positions among equally ready steps. */
    fun order(
        ids: Collection<String>,
        prerequisitesOf: (String) -> List<String>,
        desired: Map<String, Int>,
    ): List<String> {
        val within = ids.toSet()
        val unmet = within.associateWith { id -> prerequisitesOf(id).filterTo(mutableSetOf(), within::contains) }
        val dependents = within.associateWithTo(mutableMapOf()) { mutableListOf<String>() }
        unmet.forEach { (id, prerequisites) -> prerequisites.forEach { dependents.getValue(it).add(id) } }

        val ready = PriorityQueue(compareBy { id: String -> desired.getValue(id) })
        unmet.forEach { (id, prerequisites) -> if (prerequisites.isEmpty()) ready.add(id) }

        val ordered = ArrayList<String>(within.size)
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

        check(ordered.size == within.size) { "Steps could not be ordered: emitted ${ordered.size} of ${within.size}" }
        return ordered
    }
}
