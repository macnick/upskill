package com.proxify.upskill.skills.path

/**
 * How a step came to be in this learner's path.
 *
 * The distinction is honest reporting rather than bookkeeping: a model chose and ordered some
 * steps, the service inserted others because the model left needed work out, and a rule-based path
 * has neither. A client that shows "why am I seeing this step?" can lean on [AI] and [ADDED]
 * without guessing from the reason text.
 */
enum class StepOrigin {
    /** The model scheduled this step and put it where it put it. */
    AI,

    /** The service inserted this step because the model left a still-needed step out. */
    ADDED,

    /** A rule-based planner scheduled this step; no model was involved. */
    RULES,
}
