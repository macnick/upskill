package com.proxify.upskill.skills.progress.api

import jakarta.validation.constraints.Max
import jakarta.validation.constraints.Min

private const val MAX_MISSED_DAYS = 365L
private const val MIN_MINUTES_PER_DAY = 5L
private const val MAX_MINUTES_PER_DAY = 480L

/**
 * Payload accepted by `POST /api/profiles/{id}/replan`.
 *
 * Both fields describe the learner's recent reality rather than their goals: how many days slipped,
 * and - if it changed - how many minutes a day they can study now.
 *
 * [missedDays] is required but [newMinutesPerDay] is nullable: omitting the pace, or sending it as
 * null, means "same pace as before" and re-plans the order and the day estimate only.
 */
data class ReplanRequest(
    @field:Min(0)
    @field:Max(MAX_MISSED_DAYS)
    val missedDays: Int,
    @field:Min(MIN_MINUTES_PER_DAY)
    @field:Max(MAX_MINUTES_PER_DAY)
    val newMinutesPerDay: Int? = null,
)
