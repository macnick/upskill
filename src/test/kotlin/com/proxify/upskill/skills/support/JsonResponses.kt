package com.proxify.upskill.skills.support

import org.springframework.core.ParameterizedTypeReference

/**
 * A JSON object as Jackson and `RestClient` hand it over, for tests that assert on the response tree
 * rather than on a bound DTO (the reasons are in Decision D8).
 *
 * This lives here because a file-private alias cannot be shared, and two test classes in the same
 * package each declaring their own copy of it is a redeclaration error the moment the test sources
 * are compiled from scratch.
 */
typealias JsonObject = Map<String, Any?>

/** The type token `RestClient` needs to deserialize into [JsonObject]. */
val JSON_OBJECT_TYPE: ParameterizedTypeReference<JsonObject> = object : ParameterizedTypeReference<JsonObject>() {}
