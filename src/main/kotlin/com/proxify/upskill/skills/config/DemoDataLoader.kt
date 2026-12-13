package com.proxify.upskill.skills.config

import com.proxify.upskill.skills.catalog.GoalType
import com.proxify.upskill.skills.path.PathService
import com.proxify.upskill.skills.path.StoredPath
import com.proxify.upskill.skills.profile.ProfileService
import com.proxify.upskill.skills.profile.SkillProfile
import com.proxify.upskill.skills.profile.api.CreateProfileRequest
import com.proxify.upskill.skills.profile.api.GoalRequest
import com.proxify.upskill.skills.profile.api.SkillAssessmentRequest
import org.slf4j.LoggerFactory
import org.springframework.boot.ApplicationArguments
import org.springframework.boot.ApplicationRunner
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Profile
import org.springframework.core.env.Environment
import org.springframework.stereotype.Component

/**
 * Seeds the demo learner for the `demo` profile and prints the one link worth pasting into a browser.
 *
 * The point is a recording that starts from a working screen instead of a form: with
 * `--spring.profiles.active=demo`, boot ends with a URL that opens the page with the persona's gaps,
 * path, progress and re-plan controls already filled in. Adding `demo-offline` restarts into the
 * rule-based planner, so the fallback can be shown by restarting rather than by breaking something.
 *
 * Seeding must be idempotent because `demo` also puts the database in a file, so the persona is already
 * there on the second boot. It is identified by the fixed id in [DemoProperties], and finding it beats
 * re-creating it: a re-plan and a few "mark done" clicks are exactly the state a second take of a
 * recording wants, and silently resetting them to write identical data again would be the worse
 * convenience. So both the profile and its path are created only when absent - and the path in
 * particular, because generating one overwrites progress by design.
 */
@Component
@Profile("demo")
@EnableConfigurationProperties(DemoProperties::class)
class DemoDataLoader(
    private val properties: DemoProperties,
    private val profileService: ProfileService,
    private val pathService: PathService,
    private val environment: Environment,
) : ApplicationRunner {
    private val log = LoggerFactory.getLogger(DemoDataLoader::class.java)

    override fun run(args: ApplicationArguments) {
        val profile = seedProfile()
        val path = seedPath(profile)
        logSummary(profile, path)
    }

    /** The seeded profile: created on first boot, read back untouched on every later one. */
    private fun seedProfile(): SkillProfile =
        profileService.find(properties.profileUuid)?.also { existing ->
            log.info("Demo profile {} already stored; leaving it and its progress alone.", existing.id)
        }
            ?: profileService
                .create(properties.profileUuid, request())
                .also { log.info("Demo profile {} created.", it.id) }

    /**
     * The stored path, or a freshly generated one.
     *
     * Reuse is the default because generating overwrites progress; [DemoProperties.regeneratePath]
     * opts out of it for the case where the point of the boot is to watch the planner choose again.
     */
    private fun seedPath(profile: SkillProfile): StoredPath {
        if (!properties.regeneratePath) {
            pathService.find(profile.id)?.let { stored ->
                log.info("Demo path for {} already stored; not regenerating it.", profile.id)
                return stored
            }
        } else {
            log.info("Demo path regeneration requested; progress on {} is replaced.", profile.id)
        }
        return pathService.generate(profile.id)
    }

    private fun logSummary(
        profile: SkillProfile,
        path: StoredPath,
    ) {
        log.info(
            "Demo persona \"{}\": {} assessed skill(s), goal at {} min/day, path of {} steps " +
                "({} minutes, ~{} days), source {}.",
            profile.goal.label,
            profile.skills.size,
            profile.goal.minutesPerDay,
            path.steps.size,
            path.totalMinutes,
            path.estimatedDays,
            path.source,
        )
        log.info("Demo page: {}", demoLink())
    }

    /**
     * The deep link that opens the page on this persona.
     *
     * The port comes from configuration rather than from the started server: `bootRun` and the
     * documented `java -jar` command both honour an explicit `--server.port`, which is all a demo needs,
     * and reading it here avoids depending on Spring's internal web-server event types. `server.port=0`
     * asks the OS for a free port, which cannot be resolved from here, so the documented default is
     * reported instead of a number nobody can guess.
     */
    internal fun demoLink(): String {
        val configured = environment.getProperty("server.port")
        val port = configured?.takeUnless { it.isBlank() || it == RANDOM_PORT } ?: DEFAULT_PORT
        return "http://localhost:$port/?profile=${properties.profileId}"
    }

    private fun request(): CreateProfileRequest =
        CreateProfileRequest(
            goal =
                GoalRequest(
                    type = goalType(),
                    label = properties.goalLabel,
                    targetSkillIds = properties.targetSkillIds,
                    minutesPerDay = properties.minutesPerDay,
                ),
            skills =
                properties.skills.map {
                    SkillAssessmentRequest(skillId = it.skillId, level = it.level, years = it.years)
                },
        )

    private fun goalType(): GoalType =
        GoalType.entries.find { it.name.equals(properties.goalType.trim(), ignoreCase = true) }
            ?: throw IllegalArgumentException(
                "upskill.demo.goal-type must be one of ${GoalType.entries.map(GoalType::name)} " +
                    "but was '${properties.goalType}'",
            )

    private companion object {
        const val DEFAULT_PORT = "8080"

        /** `server.port=0` means "ask the OS", which a log line cannot resolve from here. */
        const val RANDOM_PORT = "0"
    }
}
