package com.proxify.upskill.skills.path

/**
 * What a model said about one proposed move, once it has been read.
 *
 * [Unreadable] is separate from [Said] because they have different remedies: an unreadable reply can
 * be re-asked by describing what was wrong with it, and must never be mistaken for agreement. A
 * provider that never answered is not represented here at all - that is `LlmResult.Failure`, and the
 * caller treats it differently again, since a bad answer can be corrected and an absent one cannot.
 */
sealed interface ReorderJudgement {
    /** A verdict the caller can act on. */
    data class Said(
        val verdict: ReorderVerdict,
        val explanation: String,
    ) : ReorderJudgement

    /** The reply could not be read as JSON of the expected shape. [problems] can be sent back. */
    data class Unreadable(
        val problems: List<String>,
    ) : ReorderJudgement

    /** The provider did not answer at all. [reason] is the transport's own explanation. */
    data class Unavailable(
        val reason: String,
    ) : ReorderJudgement
}
