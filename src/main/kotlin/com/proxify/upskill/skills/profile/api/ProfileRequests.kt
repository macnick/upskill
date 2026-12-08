package com.proxify.upskill.skills.profile.api

import com.proxify.upskill.skills.catalog.GoalType
import jakarta.validation.Valid
import jakarta.validation.constraints.DecimalMax
import jakarta.validation.constraints.DecimalMin
import jakarta.validation.constraints.Max
import jakarta.validation.constraints.Min
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.NotEmpty
import jakarta.validation.constraints.Size

private const val MAX_LABEL_LENGTH = 200
private const val MIN_MINUTES_PER_DAY = 5L
private const val MAX_MINUTES_PER_DAY = 480L
private const val MIN_LEVEL = 1L
private const val MAX_LEVEL = 5L
private const val MIN_YEARS = "0.0"
private const val MAX_YEARS = "50.0"

/**
 * Payload accepted by `POST /api/profiles`.
 *
 * Properties are non-null: a field the client omits entirely is a JSON binding error (also a 400),
 * while a field that is present but out of range is a Bean Validation error. Constraints therefore
 * only cover value ranges and emptiness.
 */
data class CreateProfileRequest(
    @field:Valid
    val goal: GoalRequest,
    @field:Valid
    @field:NotEmpty
    val skills: List<SkillAssessmentRequest> = emptyList(),
)

/** The goal a profile is aiming at. */
data class GoalRequest(
    val type: GoalType,
    @field:NotBlank
    @field:Size(max = MAX_LABEL_LENGTH)
    val label: String,
    @field:NotEmpty
    val targetSkillIds: List<Int> = emptyList(),
    @field:Min(MIN_MINUTES_PER_DAY)
    @field:Max(MAX_MINUTES_PER_DAY)
    val minutesPerDay: Int,
)

/** One self-assessed skill. */
data class SkillAssessmentRequest(
    @field:Min(1)
    val skillId: Int,
    @field:Min(MIN_LEVEL)
    @field:Max(MAX_LEVEL)
    val level: Int,
    @field:DecimalMin(MIN_YEARS)
    @field:DecimalMax(MAX_YEARS)
    val years: Double,
)
