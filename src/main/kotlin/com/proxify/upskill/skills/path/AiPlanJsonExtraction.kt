package com.proxify.upskill.skills.path

/**
 * Pulls a JSON document out of the text a model actually sent.
 *
 * A model asked for JSON usually sends JSON, and then sometimes wraps it in a ```json fence or
 * pads it with "Here is your plan:" - both would cost a whole request if the client were strict
 * about the exact body, and neither is a good reason to throw away an otherwise usable answer.
 * Rather than trust a regex, [findJsonObject] scans for the first balanced `{...}` span while
 * respecting string literals and backslash escapes. That handles a fence, leading prose and a
 * trailing explanation with no special cases, because all three are simply text outside the braces.
 *
 * Text with no balanced object yields null so the caller can report a readable error; nothing here
 * throws, which matters because this code runs on content a model wrote.
 */
internal object AiPlanJsonExtraction {
    /**
     * The outermost JSON object inside [text], or null when no `{` is ever closed.
     *
     * The result is the first object that opens, not the largest: a model that explains a second
     * candidate after the first has already committed to the first one, and picking the longest
     * span would merge two documents into invalid JSON.
     */
    fun findJsonObject(text: String): String? {
        val start = text.indexOf('{')
        if (start < 0 || openedInsideArray(text, start)) {
            return null
        }
        return closingSpan(text, start)
    }

    /**
     * True when the brace at [start] opens an array element rather than a document.
     *
     * A model that answers `[{"stepId": "a"}, ...]` returned a list of steps, not a plan. Reading the
     * first element as though it were the whole plan would report "your plan schedules no steps",
     * which describes our misreading rather than the model's mistake, so the text is rejected
     * instead - the caller re-prompts with a message the model can actually act on.
     */
    private fun openedInsideArray(
        text: String,
        start: Int,
    ): Boolean = text.substring(0, start).trimEnd().endsWith("[")

    /** Walks [text] from [start] to the brace that closes the object opened there. */
    private fun closingSpan(
        text: String,
        start: Int,
    ): String? {
        var depth = 0
        var inString = false
        var escaped = false
        for (index in start until text.length) {
            val char = text[index]
            when {
                escaped -> escaped = false
                inString && char == '\\' -> escaped = true
                inString && char == '"' -> inString = false
                !inString && char == '"' -> inString = true
                !inString && char == '{' -> depth++
                !inString && char == '}' -> {
                    depth--
                    if (depth == 0) {
                        return text.substring(start, index + 1)
                    }
                }
            }
        }
        return null
    }
}
