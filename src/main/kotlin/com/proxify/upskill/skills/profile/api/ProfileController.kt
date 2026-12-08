package com.proxify.upskill.skills.profile.api

import com.proxify.upskill.skills.profile.ProfileService
import jakarta.validation.Valid
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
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

    @GetMapping("/{id}")
    fun get(
        @PathVariable id: UUID,
    ): ProfileResponse = service.toResponse(service.get(id))

    private fun locationOf(id: UUID): URI =
        ServletUriComponentsBuilder
            .fromCurrentRequest()
            .path("/{id}")
            .buildAndExpand(id)
            .toUri()
}
