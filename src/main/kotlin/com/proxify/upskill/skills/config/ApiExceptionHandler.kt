package com.proxify.upskill.skills.config

import com.proxify.upskill.skills.path.PathNotFoundException
import com.proxify.upskill.skills.path.PathVersionConflictException
import com.proxify.upskill.skills.path.ReorderException
import com.proxify.upskill.skills.path.ReorderStepNotFoundException
import com.proxify.upskill.skills.path.ReorderValidationException
import com.proxify.upskill.skills.profile.DuplicateSkillIdsException
import com.proxify.upskill.skills.profile.ProfileNotFoundException
import com.proxify.upskill.skills.profile.UnknownSkillException
import com.proxify.upskill.skills.progress.PrerequisitesIncompleteException
import com.proxify.upskill.skills.progress.ProgressException
import com.proxify.upskill.skills.progress.StepNotFoundException
import org.springframework.http.HttpStatus
import org.springframework.http.ProblemDetail
import org.springframework.http.converter.HttpMessageNotReadableException
import org.springframework.validation.FieldError
import org.springframework.web.bind.MethodArgumentNotValidException
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.RestControllerAdvice
import org.springframework.web.method.annotation.HandlerMethodValidationException
import java.net.URI
import java.time.Instant

/**
 * Single translation point from failures into RFC 9457 problem responses.
 *
 * Kept in the `config` package so every feature's controller shares one error contract.
 */
@RestControllerAdvice
class ApiExceptionHandler {
    /** Bean Validation failures on a `@Valid @RequestBody`. */
    @ExceptionHandler(MethodArgumentNotValidException::class)
    fun handleValidation(exception: MethodArgumentNotValidException): ProblemDetail =
        validationProblem(exception.fieldErrors.map(FieldError::violation))

    /** Constraint violations reported against handler method parameters. */
    @ExceptionHandler(HandlerMethodValidationException::class)
    fun handleMethodValidation(exception: HandlerMethodValidationException): ProblemDetail =
        validationProblem(
            exception.parameterValidationResults.flatMap { result ->
                val parameter = result.methodParameter.parameterName ?: "argument"
                result.resolvableErrors.map { Violation(parameter, it.defaultMessage ?: "is invalid") }
            },
        )

    /** A skill id the taxonomy does not know. */
    @ExceptionHandler(UnknownSkillException::class)
    fun handleUnknownSkill(exception: UnknownSkillException): ProblemDetail =
        problem(
            status = HttpStatus.BAD_REQUEST,
            title = "Unknown skill",
            detail = exception.messageOr("Skill ids are not present in the taxonomy"),
            type = UNKNOWN_SKILL_TYPE,
        ).withProperty("unknownSkillIds", exception.skillIds.sorted())

    /** The same skill assessed twice in one request. */
    @ExceptionHandler(DuplicateSkillIdsException::class)
    fun handleDuplicateSkills(exception: DuplicateSkillIdsException): ProblemDetail =
        problem(
            status = HttpStatus.BAD_REQUEST,
            title = "Duplicate skill",
            detail = exception.messageOr("Each skill may be assessed only once"),
            type = DUPLICATE_SKILL_TYPE,
        ).withProperty("duplicateSkillIds", exception.skillIds.sorted())

    /** No stored profile matches the requested id. */
    @ExceptionHandler(ProfileNotFoundException::class)
    fun handleNotFound(exception: ProfileNotFoundException): ProblemDetail =
        problem(
            status = HttpStatus.NOT_FOUND,
            title = "Profile not found",
            detail = exception.messageOr("No such profile"),
            type = PROFILE_NOT_FOUND_TYPE,
        ).withProperty("profileId", exception.profileId.toString())

    /** No generated path for the requested profile. */
    @ExceptionHandler(PathNotFoundException::class)
    fun handlePathNotFound(exception: PathNotFoundException): ProblemDetail =
        problem(
            status = HttpStatus.NOT_FOUND,
            title = "Path not found",
            detail = exception.messageOr("No learning path generated yet"),
            type = PATH_NOT_FOUND_TYPE,
        ).withProperty("profileId", exception.profileId.toString())

    /**
     * The path changed underneath a request that was about to overwrite it (Decision D22).
     *
     * A 409 and not a 500 because nothing is broken - another request simply got there first, and
     * the client's own copy of the path is stale. Re-reading the path and retrying is the correct
     * client behaviour; marking progress already does that retry on the server's own behalf.
     */
    @ExceptionHandler(PathVersionConflictException::class)
    fun handlePathConflict(exception: PathVersionConflictException): ProblemDetail =
        problem(
            status = HttpStatus.CONFLICT,
            title = "Path changed concurrently",
            detail = exception.messageOr("Another request changed this path first; reload it and retry"),
            type = PATH_VERSION_CONFLICT_TYPE,
        ).withProperty("profileId", exception.profileId.toString())

    /**
     * Progress failures: a step that is not in this profile's path (404), and a step the path is not
     * ready for yet (409).
     *
     * One handler for the sealed family rather than one per subclass: these are two ways of saying the
     * same thing about the same resource, and the exhaustive `when` means a third failure cannot be
     * added to [ProgressException] without a compile error here.
     *
     * The second case is a 409 and not a 400 because the request itself is well-formed and the step
     * exists - it is the state of the path that makes it unacceptable right now - and `pendingStepIds`
     * names what to finish first, which is what a client needs in order to retry usefully.
     */
    @ExceptionHandler(ProgressException::class)
    fun handleProgress(exception: ProgressException): ProblemDetail =
        when (exception) {
            is StepNotFoundException ->
                problem(
                    status = HttpStatus.NOT_FOUND,
                    title = "Step not found",
                    detail = exception.messageOr("No such step in this path"),
                    type = STEP_NOT_FOUND_TYPE,
                )

            is PrerequisitesIncompleteException ->
                problem(
                    status = HttpStatus.CONFLICT,
                    title = "Prerequisites not complete",
                    detail = exception.messageOr("Complete the prerequisite steps first"),
                    type = PREREQUISITES_INCOMPLETE_TYPE,
                ).withProperty("pendingStepIds", exception.pendingStepIds)
        }.withProperty("profileId", exception.profileId.toString())
            .withProperty("stepId", exception.stepId)

    /**
     * Reorder-proposal failures: a step that is not in this profile's path (404), and a proposal that
     * cannot be carried out as it stands (400).
     *
     * The 400 case reuses the Bean Validation problem shape, field and message included, because a
     * proposal the service cannot act on - a position outside the path, a move that would change
     * nothing, a move that would displace finished work - is exactly what that contract describes: the
     * request was understood, and a named field has to change before it can be carried out. Answering
     * with a REJECT verdict instead would blame the learner's idea for a mistake in their request.
     *
     * One handler for the sealed family, as with [ProgressException]: the exhaustive `when` means a
     * third failure cannot be added to [ReorderException] without a compile error here.
     */
    @ExceptionHandler(ReorderException::class)
    fun handleReorder(exception: ReorderException): ProblemDetail =
        when (exception) {
            is ReorderValidationException -> validationProblem(listOf(exception.toViolation()))

            is ReorderStepNotFoundException ->
                problem(
                    status = HttpStatus.NOT_FOUND,
                    title = "Step not in path",
                    detail = exception.messageOr("No such step in this path"),
                    type = REORDER_STEP_NOT_FOUND_TYPE,
                )
        }.withProperty("profileId", exception.profileId.toString())
            .withProperty("stepId", exception.stepId)

    /** Unparseable JSON or an unknown enum value; the detail is kept generic on purpose. */
    @ExceptionHandler(HttpMessageNotReadableException::class)
    fun handleUnreadable(exception: HttpMessageNotReadableException): ProblemDetail =
        problem(
            status = HttpStatus.BAD_REQUEST,
            title = "Malformed request body",
            detail = "Request body could not be read; check field names, types and enum values.",
            type = MALFORMED_TYPE,
        )

    private fun Throwable.messageOr(fallback: String): String = message?.takeIf { it.isNotBlank() } ?: fallback

    private companion object {
        private const val UNKNOWN_SKILL_TYPE = "https://upskill.dev/problems/unknown-skill"
        private const val DUPLICATE_SKILL_TYPE = "https://upskill.dev/problems/duplicate-skill"
        private const val PROFILE_NOT_FOUND_TYPE = "https://upskill.dev/problems/profile-not-found"
        private const val PATH_NOT_FOUND_TYPE = "https://upskill.dev/problems/path-not-found"
        private const val PATH_VERSION_CONFLICT_TYPE = "https://upskill.dev/problems/path-version-conflict"
        private const val STEP_NOT_FOUND_TYPE = "https://upskill.dev/problems/step-not-found"
        private const val PREREQUISITES_INCOMPLETE_TYPE = "https://upskill.dev/problems/prerequisites-incomplete"
        private const val REORDER_STEP_NOT_FOUND_TYPE = "https://upskill.dev/problems/reorder-step-not-found"
        private const val MALFORMED_TYPE = "https://upskill.dev/problems/malformed-request-body"
    }
}

/** One field-level constraint violation rendered into the problem's `errors` list. */
private data class Violation(
    val field: String,
    val message: String,
)

private fun FieldError.violation(): Violation = Violation(field, defaultMessage ?: "is invalid")

/** A proposal that cannot be carried out, described against the field that has to change. */
private fun ReorderValidationException.toViolation(): Violation =
    Violation(fieldName, message?.takeIf { it.isNotBlank() } ?: FALLBACK_REORDER_VALIDATION)

private fun ProblemDetail.withProperty(
    name: String,
    value: Any?,
): ProblemDetail =
    apply {
        setProperty(name, value)
    }

/**
 * The rendering half of [ApiExceptionHandler]: how a title, a detail and a type become an RFC 9457
 * problem body.
 *
 * File-private functions rather than methods, so the advice holds the mapping from exception to status
 * and nothing about how a `ProblemDetail` is assembled. Every problem carries a `timestamp`, which is
 * the one field no handler should be able to forget.
 */
private fun problem(
    status: HttpStatus,
    title: String,
    detail: String,
    type: String,
): ProblemDetail =
    ProblemDetail
        .forStatusAndDetail(status, detail)
        .apply {
            this.title = title
            setType(URI.create(type))
            setProperty("timestamp", Instant.now().toString())
        }

private fun validationProblem(errors: List<Violation>): ProblemDetail =
    problem(
        status = HttpStatus.BAD_REQUEST,
        title = "Validation failed",
        detail = errors.joinToString("; ") { "${it.field} ${it.message}" }.ifBlank { DETAIL_NO_FIELDS },
        type = VALIDATION_TYPE,
    ).withProperty(
        "errors",
        errors.map { mapOf("field" to it.field, "message" to it.message) },
    )

private const val DETAIL_NO_FIELDS = "Request body is invalid"
private const val VALIDATION_TYPE = "https://upskill.dev/problems/validation-failed"
private const val FALLBACK_REORDER_VALIDATION = "The proposal cannot be carried out as it stands"
