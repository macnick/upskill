package com.proxify.upskill.skills.config

import com.proxify.upskill.skills.catalog.GoalType
import com.proxify.upskill.skills.path.PathService
import com.proxify.upskill.skills.profile.ProfileService
import com.proxify.upskill.skills.progress.ProgressService
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.DefaultApplicationArguments
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.test.context.ActiveProfiles
import org.springframework.transaction.annotation.Transactional

/**
 * The demo persona the video starts from, asserted through the real services rather than through the
 * loader's log output: a Python developer whose profile, path, and progress are all consistent with it.
 *
 * Each test pins its own in-memory database. Inheriting the `demo` profile's file-backed URL would write
 * `./upskill.mv.db` next to the build during a test run, which is exactly the side effect a test must not
 * have.
 *
 * Note the explicit [DemoDataLoader.run] in [seed]: `@SpringBootTest` builds the context but never calls
 * `ApplicationRunner` beans, which only `SpringApplication.run` does. So the seeding has to be driven by
 * the test - what is under test here is what the runner does, not Spring's promise to call it.
 */
@SpringBootTest(
    properties = [
        "spring.datasource.url=jdbc:h2:mem:demo-loader-test;DB_CLOSE_DELAY=-1",
    ],
)
@ActiveProfiles("demo")
@Transactional
class DemoDataLoaderTest {
    @Autowired
    private lateinit var loader: DemoDataLoader

    @Autowired
    private lateinit var profileService: ProfileService

    @Autowired
    private lateinit var pathService: PathService

    @Autowired
    private lateinit var progressService: ProgressService

    @Autowired
    private lateinit var properties: DemoProperties

    @BeforeEach
    fun seed() {
        loader.run(DefaultApplicationArguments())
    }

    @Test
    fun `the persona is seeded and readable through the profile API`() {
        val profile = profileService.find(properties.profileUuid)
        assertThat(profile).isNotNull
        require(profile != null)

        assertThat(profile.goal.label).isEqualTo("Kotlin + Spring Boot backend")
        assertThat(profile.goal.type).isEqualTo(GoalType.STACK)
        assertThat(profile.goal.targetSkillIds).containsExactlyInAnyOrder(124, 80)
        assertThat(profile.goal.minutesPerDay).isEqualTo(30)
        assertThat(profile.skills.map { it.skillId to it.level })
            .containsExactlyInAnyOrder(75 to 4, 92 to 3, 377 to 3, 13 to 2)
        assertThat(profile.skills.map { it.years }).containsExactlyInAnyOrder(3.0, 3.0, 2.5, 1.0)

        // The spec names the skills, not just their ids: a mis-keyed taxonomy id would still add up here,
        // so check the names the page will actually show.
        val names = profileService.toResponse(profile).skills.map { it.name }
        assertThat(names).contains("Python", "SQL", "REST API", "Docker")
    }

    @Test
    fun `running the loader generates a path for the persona`() {
        val path = pathService.find(properties.profileUuid)
        assertThat(path).isNotNull
        assertThat(path!!.steps).isNotEmpty
        // Thirty minutes a day over a Kotlin and Spring Boot gap is more than one day, which is what the
        // demo needs in order to show a schedule rather than a single afternoon.
        assertThat(path.estimatedDays).isGreaterThan(1)
    }

    @Test
    fun `a second boot keeps completed progress`() {
        val profileId = properties.profileUuid
        val firstStep =
            pathService
                .find(profileId)!!
                .steps
                .first()
                .stepId
        progressService.complete(profileId, firstStep)

        loader.run(DefaultApplicationArguments())

        val reloaded = profileService.find(profileId)
        assertThat(reloaded).isNotNull
        assertThat(reloaded!!.skills.map { it.skillId to it.level })
            .containsExactlyInAnyOrder(75 to 4, 92 to 3, 377 to 3, 13 to 2)

        val path = pathService.find(profileId)
        assertThat(path).isNotNull
        val statuses = path!!.steps.associate { it.stepId to it.status.name }
        assertThat(statuses[firstStep]).isEqualTo("DONE")
        assertThat(statuses.values.count { it == "DONE" }).isEqualTo(1)
    }

    @Test
    fun `the persona is reachable from the link the loader prints`() {
        val link = loader.demoLink()
        assertThat(link).isEqualTo("http://localhost:8080/?profile=${properties.profileId}")

        // A link pointing at a persona that is not stored would be worse than no link at all: the page
        // would answer "profile not found" on the very URL the README tells you to open.
        assertThat(profileService.find(properties.profileUuid)).isNotNull
    }

    @Test
    fun `the seeded profile is the only one and appears in the list`() {
        val listed = profileService.list(limit = 20)
        assertThat(listed.map { it.id }).containsExactly(properties.profileUuid)
    }
}
