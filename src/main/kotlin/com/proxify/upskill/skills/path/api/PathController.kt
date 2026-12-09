package com.proxify.upskill.skills.path.api

import com.proxify.upskill.skills.path.PathService
import org.springframework.http.MediaType
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import java.util.UUID

/**
 * Generates and reads a profile's learning path.
 *
 * POST recomputes from the profile's current skills and replaces the stored path, so calling it
 * again after updating a profile is how a learner re-plans. GET never computes; it reads what is
 * stored, or 404s if none exists yet.
 */
@RestController
@RequestMapping("/api/profiles", produces = [MediaType.APPLICATION_JSON_VALUE])
class PathController(
    private val service: PathService,
) {
    @PostMapping("/{id}/path")
    fun generate(
        @PathVariable id: UUID,
    ): PathResponse = service.toResponse(service.generate(id))

    @GetMapping("/{id}/path")
    fun get(
        @PathVariable id: UUID,
    ): PathResponse = service.toResponse(service.get(id))
}
