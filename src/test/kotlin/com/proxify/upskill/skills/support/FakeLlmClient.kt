package com.proxify.upskill.skills.support

import com.proxify.upskill.skills.llm.LlmClient
import com.proxify.upskill.skills.llm.LlmFailureKind
import com.proxify.upskill.skills.llm.LlmResult

/**
 * A scripted stand-in for the model: [answers] and [fails] queue replies, [requestCount] counts what
 * was asked.
 *
 * It replaces an [LlmClient] bean rather than emulating a provider, so it replies in the shapes the
 * interface actually has instead of mimicking HTTP. When the script runs out it answers with a
 * failure instead of throwing, because the interface promises never to throw and a fake that breaks
 * that promise would test the fake rather than the code under it.
 */
class FakeLlmClient : LlmClient {
    /** Every request the planner made, oldest first, so a test can read what was actually sent. */
    val calls = mutableListOf<Call>()

    /** How many times the planner asked. Every budget rule is stated in terms of this. */
    val requestCount: Int
        get() = calls.size

    /** One recorded request. */
    data class Call(
        val system: String,
        val user: String,
    )

    private val script = ArrayDeque<LlmResult>()

    /** Queues one successful reply per entry, in order. */
    fun answers(vararg texts: String): FakeLlmClient = apply { texts.forEach { script.addLast(LlmResult.Success(it)) } }

    /** Queues one provider failure. */
    fun fails(
        reason: String,
        kind: LlmFailureKind,
    ): FakeLlmClient = apply { script.addLast(LlmResult.Failure(reason, kind)) }

    /**
     * Empties the script and the recorded calls.
     *
     * Needed because a fake injected as a bean outlives the test that used it - Spring caches the
     * context, so without a reset the second test inherits the first's call count and every budget
     * assertion measures the wrong thing.
     */
    fun reset(): FakeLlmClient =
        apply {
            calls.clear()
            script.clear()
        }

    override fun complete(
        system: String,
        user: String,
    ): LlmResult {
        calls += Call(system, user)
        return script.removeFirstOrNull()
            ?: LlmResult.Failure("FakeLlmClient ran out of scripted answers", LlmFailureKind.EMPTY)
    }
}
