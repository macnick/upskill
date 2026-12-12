package com.proxify.upskill.skills.path

/**
 * What the model had to say about one proposed move, after the calling budget was spent.
 *
 * [Said] is an opinion; the other two are the absence of one, and the distinction is not academic -
 * the service applies a move the model objected to never, but applies a move the model was never asked
 * about successfully, with [notice][ReorderDecision] saying so. Conflating "the model refused" with "the
 * model was not there" would let an outage silently freeze a learner's path.
 *
 * [reason] on the two failures is written for a log and quoted to the learner: it comes from the client
 * or the parser, and the learner deserves to read the real explanation rather than our paraphrase.
 */
sealed interface ReorderAdvice {
    /** The model answered the question. */
    data class Said(
        val verdict: ReorderVerdict,
        val explanation: String,
    ) : ReorderAdvice

    /** The provider did not answer, on the first call or the second. */
    data class ModelAbsent(
        val reason: String,
    ) : ReorderAdvice

    /** Two answers arrived and neither could be read. */
    data class Undecidable(
        val reason: String,
    ) : ReorderAdvice
}
