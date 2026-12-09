package com.proxify.upskill.skills.path

/**
 * Where a scheduled step stands for the learner.
 *
 * A freshly generated path is all [TODO]; a step moves to [DONE] when the learner reports finishing
 * it, which is what lets percent-complete and the next step be derived rather than stored.
 */
enum class StepStatus {
    TODO,
    DONE,
}
