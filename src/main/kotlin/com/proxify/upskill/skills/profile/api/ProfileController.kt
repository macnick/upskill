package com.proxify.upskill.skills.profile.api

import com.proxify.upskill.skills.profile.ProfileService
import com.proxify.upskill.skills.profile.SkillProfile
import jakarta.validation.Valid
import jakarta.validation.constraints.Max
import jakarta.validation.constraints.Min
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.servlet.support.ServletUriComponentsBuilder
import java.net.URI
import java.util.UUID

/** Creates and reads skill profiles. */
@RestController
@RequestMapping("/api/profiles", produces = [MediaType.APPLICATION_JSON_VALUE])
class ProfileController(
    private val service: ProfileService,
) {
    @PostMapping(consumes = [MediaType.APPLICATION_JSON_VALUE])
    fun create(
        @Valid @RequestBody request: CreateProfileRequest,
    ): ResponseEntity<ProfileResponse> {
        val profile = service.create(request)
        return ResponseEntity.created(locationOf(profile.id)).body(service.toResponse(profile))
    }

    /**
     * The stored profiles, newest first.
     *
     * A profile is addressed by a random UUID that the client has to already know, so without this the
     * only way back into saved work is to have kept the id. The page from step 14 can only create, which
     * is fine until a restart or a second browser and the saved path becomes unreachable - see Decision
     * D20.
     */
    @GetMapping
    fun list(
        @RequestParam(defaultValue = DEFAULT_LIST_LIMIT_TEXT)
        @Min(MIN_LIST_LIMIT)
        @Max(MAX_LIST_LIMIT)
        limit: Int,
    ): List<ProfileSummaryResponse> = service.list(limit).map(::summaryOf)

    @GetMapping("/{id}")
    fun get(
        @PathVariable id: UUID,
    ): ProfileResponse = service.toResponse(service.get(id))

    /**
     * The list shape, deliberately smaller than [ProfileResponse]: a picker is choosing between
     * profiles by their goal, and the assessments are one extra fetch for whichever is chosen. Whether a
     * profile already has a path is not reported here because that would make this endpoint depend on
     * the path package; the page asks `/path` and handles "not yet" as the empty state it is.
     */
    private fun summaryOf(profile: SkillProfile): ProfileSummaryResponse =
        ProfileSummaryResponse(
            id = profile.id.toString(),
            createdAt = profile.createdAt,
            goalLabel = profile.goal.label,
            goalType = profile.goal.type.name,
            minutesPerDay = profile.goal.minutesPerDay,
            skillCount = profile.skills.size,
        )

    private fun locationOf(id: UUID): URI =
        ServletUriComponentsBuilder
            .fromCurrentRequest()
            .path("/{id}")
            .buildAndExpand(id)
            .toUri()

    private companion object {
        const val DEFAULT_LIST_LIMIT_TEXT = "20"

        /**
         * Mirrors the service's own bounds, so an out-of-range `limit` is a 400 with a field violation
         * rather than the 500 an untranslated `IllegalArgumentException` from the service would give.
         * The service keeps its `require` as the invariant for non-HTTP callers.
         */
        const val MIN_LIST_LIMIT: Long = ProfileService.MIN_LIST_LIMIT.toLong()
        const val MAX_LIST_LIMIT: Long = ProfileService.MAX_LIST_LIMIT.toLong()
    }
}
