package com.proxify.upskill.skills.support

import ch.qos.logback.classic.Level
import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.read.ListAppender
import org.slf4j.LoggerFactory

/**
 * Captures what a class actually logged, for the cases where a log line *is* the behaviour.
 *
 * Spring Boot 4.2 ships no test helper for this, so it is the logback [ListAppender] directly: build
 * it before the code under test runs, read [messagesAt], and let [close] put the logger back exactly
 * as it was. Levels are forced on construction because a test must not depend on the level the rest of
 * the suite happens to leave behind, and DEBUG is captured by default so that "this line, and not
 * another one" is a claim a test can actually make.
 */
class LogCapture(
    target: Class<*>,
    captureFrom: Level = Level.DEBUG,
) : AutoCloseable {
    private val logger: Logger =
        (LoggerFactory.getLogger(target) as? Logger)
            ?: throw IllegalStateException(
                "LogCapture needs a logback logger; ${target.name} resolved to " +
                    LoggerFactory.getLogger(target).javaClass.name,
            )

    private val previousLevel = logger.level

    private val appender = ListAppender<ILoggingEvent>().apply { start() }

    /** Every event captured, in order, for assertions the rendered-message helpers cannot express. */
    val events: List<ILoggingEvent> get() = appender.list

    /** Rendered messages logged at [level] since capture started, in order. */
    fun messagesAt(level: Level): List<String> = events.filter { it.level == level }.map { it.formattedMessage }

    /** As [messagesAt], narrowed to lines containing [text]. */
    fun messagesContaining(
        level: Level,
        text: String,
    ): List<String> = messagesAt(level).filter { it.contains(text) }

    /** Forgets everything captured so far, so a test can ignore set-up noise. */
    fun clear() {
        appender.list.clear()
    }

    override fun close() {
        logger.detachAppender(appender)
        logger.level = previousLevel
    }

    init {
        logger.level = captureFrom
        logger.addAppender(appender)
    }
}
