package com.proxify.upskill.skills.path

/**
 * Whole days of study needed for [totalMinutes] at [minutesPerDay], rounded up so a part-day still
 * counts as a day.
 *
 * One definition because both the planner and re-planning publish `estimatedDays`, and a client that
 * sees two different answers for the same work would have no way to tell which to believe. Integer
 * ceil division: adding `minutesPerDay - 1` before dividing pushes any remainder into the next whole
 * day, and zero minutes stays zero.
 *
 * [minutesPerDay] is bounded to 5..480 by the request that sets it and by [StoredPath], so the
 * divisor is never zero and no guard is needed.
 */
internal fun daysNeeded(
    totalMinutes: Int,
    minutesPerDay: Int,
): Int = (totalMinutes + minutesPerDay - 1) / minutesPerDay
