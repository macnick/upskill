package com.proxify.upskill.skills.config

import com.proxify.upskill.skills.path.PathNotFoundException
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

    /** Unparseable JSON or an unknown enum value; the detail is kept generic on purpose. */
    @ExceptionHandler(HttpMessageNotReadableException::class)
    fun handleUnreadable(exception: HttpMessageNotReadableException): ProblemDetail =
        problem(
            status = HttpStatus.BAD_REQUEST,
            title = "Malformed request body",
            detail = "Request body could not be read; check field names, types and enum values.",
            type = MALFORMED_TYPE,
        )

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

    private fun Throwable.messageOr(fallback: String): String = message?.takeIf { it.isNotBlank() } ?: fallback

    private companion object {
        private const val DETAIL_NO_FIELDS = "Request body is invalid"
        private const val VALIDATION_TYPE = "https://upskill.dev/problems/validation-failed"
        private const val UNKNOWN_SKILL_TYPE = "https://upskill.dev/problems/unknown-skill"
        private const val DUPLICATE_SKILL_TYPE = "https://upskill.dev/problems/duplicate-skill"
        private const val PROFILE_NOT_FOUND_TYPE = "https://upskill.dev/problems/profile-not-found"
        private const val PATH_NOT_FOUND_TYPE = "https://upskill.dev/problems/path-not-found"
        private const val STEP_NOT_FOUND_TYPE = "https://upskill.dev/problems/step-not-found"
        private const val PREREQUISITES_INCOMPLETE_TYPE = "https://upskill.dev/problems/prerequisites-incomplete"
        private const val MALFORMED_TYPE = "https://upskill.dev/problems/malformed-request-body"
    }
}

/** One field-level constraint violation rendered into the problem's `errors` list. */
private data class Violation(
    val field: String,
    val message: String,
)

private fun FieldError.violation(): Violation = Violation(field, defaultMessage ?: "is invalid")

private fun ProblemDetail.withProperty(
    name: String,
    value: Any?,
): ProblemDetail =
    apply {
        setProperty(name, value)
    }
