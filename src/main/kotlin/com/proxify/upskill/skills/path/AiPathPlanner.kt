package com.proxify.upskill.skills.path

import com.proxify.upskill.skills.catalog.SkillTaxonomy
import com.proxify.upskill.skills.catalog.StepCatalog
import com.proxify.upskill.skills.gap.GapResult
import com.proxify.upskill.skills.llm.LlmClient
import com.proxify.upskill.skills.llm.LlmResult
import com.proxify.upskill.skills.profile.SkillProfile
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component

/**
 * Plans a learning path with a model, and with the deterministic planner whenever the model's
 * answer cannot be trusted.
 *
 * The flow is fixed, and so is its budget: build a prompt from the profile and the gap analysis,
 * ask the model once, parse and validate the answer, and if it has *any* defect ask exactly once
 * more with those defects named. Two model requests per call, then the fallback planner. Never a
 * third attempt - a model that misunderstood once usually misunderstands the same way twice, and a
 * learner waiting on a page should not pay for that optimism.
 *
 * Nothing the model says reaches the path unexamined: [AiPlanParser] and [AiPlanValidator] stand in
 * front of every field, and a path is only labelled [PathSource.AI] once both agree with it. Where
 * the model produced a good plan that simply left work out, that plan is kept and the missing steps
 * are scheduled back in - see [AiPlanAdapter].
 */
@Component
class AiPathPlanner(
    private val llm: LlmClient,
    private val parser: AiPlanParser,
    private val validator: AiPlanValidator,
    private val fallback: FallbackPathPlanner,
    private val catalog: StepCatalog,
    private val taxonomy: SkillTaxonomy,
) {
    private val log = LoggerFactory.getLogger(AiPathPlanner::class.java)

    /**
     * Model-planned path for [gap], or the rule-based one with a [PathPlan.notice] explaining why
     * the model was not used.
     *
     * A learner with nothing to study never reaches the model at all: with an empty `missing` set
     * there is no order to choose, so the deterministic plan is returned as-is and the request costs
     * nothing.
     *
     * Each call leaves exactly one INFO line naming the source, the model requests spent and the
     * duration. The request count is what makes the budget above observable from the outside: a log
     * that says `llmCalls=2` proves the rule, and a third would be equally visible.
     */
    fun plan(
        gap: GapResult,
        profile: SkillProfile,
    ): PathPlan {
        val startedAtNanos = System.nanoTime()
        val generated =
            if (gap.missing.isEmpty()) {
                Planned(rulePlan(gap, profile, notice = null), llmCalls = 0)
            } else {
                askOnceOrTwice(gap, profile)
            }
        log.info(
            "Path generated: source={}, llmCalls={}, durationMs={}",
            generated.plan.source,
            generated.llmCalls,
            (System.nanoTime() - startedAtNanos) / NANOS_PER_MILLI,
        )
        return generated.plan
    }

    private fun askOnceOrTwice(
        gap: GapResult,
        profile: SkillProfile,
    ): Planned {
        val opening = PromptTemplates.userMessage(profile, taxonomy, gap, catalog)

        // A provider that never answered is not asked again: it does not get better one second
        // later, and the retry exists for answers that can be improved by being corrected.
        return when (val first = ask(opening, gap, profile)) {
            is Outcome.Plan -> Planned(first.plan, llmCalls = 1)
            is Outcome.Unreachable -> Planned(rulePlan(gap, profile, noticeFor(first.reason)), llmCalls = 1)
            // The second ask is the last one either way, so it has no count to report: the one below
            // plus the one it spends is the whole budget, which is all the arithmetic this needs.
            is Outcome.Rejected -> {
                val correction = PromptTemplates.correction(opening, first.problems)
                Planned(askAgain(correction, gap, profile), llmCalls = 2)
            }
        }
    }

    /**
     * The one retry, which ends the conversation: a usable plan, or the rules with the reason the
     * second answer was not usable.
     */
    private fun askAgain(
        correction: String,
        gap: GapResult,
        profile: SkillProfile,
    ): PathPlan =
        when (val second = ask(correction, gap, profile)) {
            is Outcome.Plan -> second.plan
            is Outcome.Unreachable -> rulePlan(gap, profile, noticeFor(second.reason))
            is Outcome.Rejected -> rulePlan(gap, profile, noticeFor(second.problems.first()))
        }

    /**
     * One model request: ask, parse, validate.
     *
     * A transport failure is separated from a bad answer because they deserve different retries -
     * only the bad answer can be improved by being told what was wrong with it.
     */
    private fun ask(
        userMessage: String,
        gap: GapResult,
        profile: SkillProfile,
    ): Outcome {
        val reply = llm.complete(PromptTemplates.SYSTEM, userMessage)
        if (reply !is LlmResult.Success) {
            return Outcome.Unreachable((reply as LlmResult.Failure).reason)
        }
        return when (val parsed = parser.parse(reply.text)) {
            is AiPlanParseResult.Invalid -> Outcome.Rejected(parsed.errors)
            is AiPlanParseResult.Valid -> validate(parsed.plan, gap, profile)
        }
    }

    private fun validate(
        plan: AiPlan,
        gap: GapResult,
        profile: SkillProfile,
    ): Outcome =
        when (val result = validator.validate(plan, gap, catalog)) {
            is AiPlanValidationResult.Invalid -> Outcome.Rejected(result.messages)
            is AiPlanValidationResult.Valid -> Outcome.Plan(AiPlanAdapter.toPathPlan(result, gap, profile, catalog))
        }

    private fun rulePlan(
        gap: GapResult,
        profile: SkillProfile,
        notice: String?,
    ): PathPlan = fallback.plan(gap, profile, catalog).asPlan(gap).copy(notice = notice)

    private fun noticeFor(reason: String): String = "$FALLBACK_NOTICE_PREFIX$reason"

    /**
     * What one model request produced: a usable plan, a rejection whose problems can be reported
     * back, or a provider that never answered.
     */
    private sealed interface Outcome {
        data class Plan(
            val plan: PathPlan,
        ) : Outcome

        data class Rejected(
            val problems: List<String>,
        ) : Outcome

        data class Unreachable(
            val reason: String,
        ) : Outcome
    }

    /** A finished plan together with how many model requests it took to produce. */
    private data class Planned(
        val plan: PathPlan,
        val llmCalls: Int,
    )

    private companion object {
        const val FALLBACK_NOTICE_PREFIX = "AI planner unavailable, used rule-based plan: "
        const val NANOS_PER_MILLI = 1_000_000L
    }
}
