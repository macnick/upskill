package com.proxify.upskill.skills.llm

import com.fasterxml.jackson.annotation.JsonInclude
import com.fasterxml.jackson.annotation.JsonProperty

/**
 * Body of an OpenAI-compatible `POST /chat/completions` call.
 *
 * [responseFormat] asks for JSON output; providers that ignore the field simply answer in plain
 * text, which the caller then has to be lenient about.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
internal data class ChatCompletionRequest(
    val model: String,
    val messages: List<ChatMessage>,
    val temperature: Double,
    @JsonProperty("response_format")
    val responseFormat: ResponseFormat?,
)

/** One message in a chat completion request. */
internal data class ChatMessage(
    val role: String,
    val content: String,
)

/** Output-mode switch; only the `type` field is part of the OpenAI wire format today. */
internal data class ResponseFormat(
    val type: String,
)
