package com.proxify.upskill.skills.progress.api

import com.proxify.upskill.skills.path.PathService
import com.proxify.upskill.skills.path.api.PathResponse
import com.proxify.upskill.skills.progress.ReplanService
import jakarta.validation.Valid
import org.springframework.http.MediaType
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import java.util.UUID

/**
 * Re-planning a learning path after the learner falls behind.
 *
 * The route hangs off the profile like the other path routes, because a re-plan is an action on the
 * path the profile owns - it does not create a new resource, it reschedules the one that exists. Like
 * completing a step, it is a POST with the reason in the body and the updated path in the response,
 * so the caller sees the new order and the new day estimate without a second round trip.
 */
@RestController
@RequestMapping("/api/profiles", produces = [MediaType.APPLICATION_JSON_VALUE])
class ReplanController(
    private val service: ReplanService,
    private val pathService: PathService,
) {
    /** Re-schedules the path of [id] and returns it, [PathResponse.replanNote] explaining what changed. */
    @PostMapping("/{id}/replan", consumes = [MediaType.APPLICATION_JSON_VALUE])
    fun replan(
        @PathVariable id: UUID,
        @Valid @RequestBody request: ReplanRequest,
    ): PathResponse =
        pathService.toResponse(
            service.replan(
                profileId = id,
                missedDays = request.missedDays,
                newMinutesPerDay = request.newMinutesPerDay,
            ),
        )
}
