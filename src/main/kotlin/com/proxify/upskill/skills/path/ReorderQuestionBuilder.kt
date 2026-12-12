package com.proxify.upskill.skills.path

import com.proxify.upskill.skills.catalog.SkillTaxonomy
import com.proxify.upskill.skills.catalog.StepCatalog
import com.proxify.upskill.skills.profile.ProfileService
import org.springframework.stereotype.Component
import java.util.UUID

/**
 * Builds the pair of messages that ask a model about one proposed move.
 *
 * A component rather than call-site code because it is the only place that knows how a stored path
 * becomes text: the taxonomy turns skill ids into names, the catalog supplies titles, estimated
 * minutes and requirements, and the path supplies order and status. Keeping that out of
 * [ReorderProposalService] leaves the flow readable, and keeps what the model sees in one file next to
 * the prompt that composes it.
 */
@Component
class ReorderQuestionBuilder(
    private val profileService: ProfileService,
    private val catalog: StepCatalog,
    private val taxonomy: SkillTaxonomy,
) {
    /** System and user messages for moving [stepId] to [newPosition] within [path]. */
    fun build(
        profileId: UUID,
        path: StoredPath,
        stepId: String,
        newPosition: Int,
        candidateOrder: List<String>,
    ): ReorderQuestion {
        val from = path.steps.indexOfFirst { it.stepId == stepId }
        val question =
            MoveQuestion(
                goalLine = goalLine(profileService.get(profileId)),
                currentOrder = path.steps.map { describe(it.stepId, path) },
                stepId = stepId,
                fromPosition = from,
                newPosition = newPosition,
                proposedOrder = candidateOrder.map { describe(it, path) },
            )
        return ReorderQuestion(
            system = ReorderPromptTemplates.SYSTEM,
            user = ReorderPromptTemplates.userMessage(question),
        )
    }

    /** The user message of the second and final call: the original ask plus what was wrong with it. */
    fun corrected(
        question: ReorderQuestion,
        problems: List<String>,
    ): ReorderQuestion = question.copy(user = ReorderPromptTemplates.correction(question.user, problems))

    private fun goalLine(profile: com.proxify.upskill.skills.profile.SkillProfile): String {
        val goal = profile.goal
        return "- ${goal.type} \"${goal.label}\", targets ${goal.targetSkillIds.joinToString { nameOf(it) }}, " +
            "${goal.minutesPerDay} minutes a day"
    }

    private fun nameOf(skillId: Int): String = "${taxonomy.byId(skillId)?.name ?: "Unknown skill"} (id $skillId)"

    private fun describe(
        stepId: String,
        path: StoredPath,
    ): String {
        val status = if (path.steps.first { it.stepId == stepId }.status == StepStatus.DONE) "done" else "to do"
        val content = catalog.byId(stepId)
        val prerequisites =
            content
                ?.prerequisites
                ?.joinToString()
                .orEmpty()
                .ifBlank { "none" }
        val minutes = content?.estMinutes ?: 0
        return "- $stepId | ${content?.title ?: stepId} | $status | $minutes min | needs: $prerequisites"
    }
}

/** One prompt: the role and reply contract, and the data. */
data class ReorderQuestion(
    val system: String,
    val user: String,
)
