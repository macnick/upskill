package com.proxify.upskill.skills.profile

import com.ninjasquad.springmockk.MockkBean
import com.proxify.upskill.skills.catalog.GoalType
import com.proxify.upskill.skills.profile.api.ProfileController
import com.proxify.upskill.skills.profile.api.ProfileResponse
import com.proxify.upskill.skills.profile.api.ProfileSkillReference
import com.proxify.upskill.skills.profile.api.SkillAssessmentResponse
import io.mockk.every
import org.hamcrest.Matchers.containsStringIgnoringCase
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.content
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.header
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import java.time.Instant
import java.util.UUID

@WebMvcTest(ProfileController::class)
class ProfileApiWebMvcTest {
    @Autowired
    private lateinit var mockMvc: MockMvc

    @MockkBean
    private lateinit var service: ProfileService

    @Test
    fun `valid request returns 201 with a location and resolved skill names`() {
        every { service.create(any()) } returns storedProfile()
        every { service.toResponse(any()) } returns storedResponse()

        perform(VALID_BODY)
            .andExpect(status().isCreated)
            .andExpect(header().string("Location", "http://localhost/api/profiles/$PROFILE_ID"))
            .andExpect(jsonPath("$.skills[0].name").value("Kotlin"))
            .andExpect(jsonPath("$.targetSkills[0].name").value("Spring Boot"))
    }

    @Test
    fun `level outside 1 to 5 is rejected`() {
        val skills = """[{"skillId":124,"level":6,"years":1.0}]"""

        perform(bodyWithSkills(skills))
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.title").value("Validation failed"))
            .andExpect(jsonPath("$.errors[0].field").value("skills[0].level"))
    }

    @Test
    fun `negative years is rejected`() {
        val skills = """[{"skillId":124,"level":3,"years":-1.0}]"""

        perform(bodyWithSkills(skills))
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.errors[0].field").value("skills[0].years"))
    }

    @Test
    fun `empty skill list is rejected`() {
        perform(bodyWithSkills("[]"))
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.errors[0].field").value("skills"))
    }

    @Test
    fun `blank goal label is rejected`() {
        val goal = """{"type":"STACK","label":"   ","targetSkillIds":[80],"minutesPerDay":30}"""

        perform(bodyWithGoal(goal))
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.errors[0].field").value("goal.label"))
    }

    @Test
    fun `minutesPerDay outside 5 to 480 is rejected`() {
        val goal = """{"type":"STACK","label":"Backend","targetSkillIds":[80],"minutesPerDay":2}"""

        perform(bodyWithGoal(goal))
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.errors[0].field").value("goal.minutesPerDay"))
    }

    @Test
    fun `empty target skill list is rejected`() {
        val goal = """{"type":"STACK","label":"Backend","targetSkillIds":[],"minutesPerDay":30}"""

        perform(bodyWithGoal(goal))
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.errors[0].field").value("goal.targetSkillIds"))
    }

    @Test
    fun `unknown goal type is a 400 binding error`() {
        val goal = """{"type":"DREAM","label":"Backend","targetSkillIds":[80],"minutesPerDay":30}"""

        perform(bodyWithGoal(goal)).andExpect(status().isBadRequest)
    }

    @Test
    fun `unknown skill id yields a 400 problem naming the id`() {
        every { service.create(any()) } throws UnknownSkillException(setOf(UNKNOWN_ID), "not present in the taxonomy")

        perform(VALID_BODY)
            .andExpect(status().isBadRequest)
            .andExpect(content().contentTypeCompatibleWith(PROBLEM_JSON))
            .andExpect(jsonPath("$.title").value("Unknown skill"))
            .andExpect(jsonPath("$.detail").value(containsStringIgnoringCase(UNKNOWN_ID.toString())))
            .andExpect(jsonPath("$.unknownSkillIds[0]").value(UNKNOWN_ID))
    }

    @Test
    fun `duplicate skill ids yield a 400 problem naming the id`() {
        every { service.create(any()) } throws DuplicateSkillIdsException(setOf(SKILL_KOTLIN))

        perform(VALID_BODY)
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.title").value("Duplicate skill"))
            .andExpect(jsonPath("$.detail").value(containsStringIgnoringCase(SKILL_KOTLIN.toString())))
    }

    private fun perform(body: String) = mockMvc.perform(post(PROFILES_URL).contentType(JSON).content(body))

    private fun bodyWithSkills(skills: String) = """{"goal":$GOAL_JSON,"skills":$skills}"""

    private fun bodyWithGoal(goal: String) = """{"goal":$goal,"skills":$ONE_SKILL}"""

    private fun storedProfile() =
        SkillProfile(
            id = PROFILE_ID,
            createdAt = CREATED_AT,
            goal = LearningGoal(GoalType.STACK, "Kotlin + Spring Boot backend", listOf(SKILL_SPRING_BOOT), 30),
            skills = listOf(SkillAssessment(SKILL_KOTLIN, level = 3, years = 1.5)),
        )

    private fun storedResponse() =
        ProfileResponse(
            id = PROFILE_ID.toString(),
            createdAt = CREATED_AT,
            goalType = GoalType.STACK.name,
            goalLabel = "Kotlin + Spring Boot backend",
            targetSkills = listOf(ProfileSkillReference(SKILL_SPRING_BOOT, "Spring Boot")),
            minutesPerDay = 30,
            skills = listOf(SkillAssessmentResponse(SKILL_KOTLIN, "Kotlin", 3, 1.5)),
        )

    private companion object {
        val PROFILE_ID: UUID = UUID.fromString("3fa85f64-5717-4562-b3fc-2c963f66afa6")
        val CREATED_AT: Instant = Instant.parse("2026-12-07T10:00:00Z")
        const val SKILL_KOTLIN = 124
        const val SKILL_SPRING_BOOT = 80
        const val UNKNOWN_ID = 9999
        const val PROBLEM_JSON = "application/problem+json"
        const val PROFILES_URL = "/api/profiles"
        val JSON: MediaType = MediaType.APPLICATION_JSON
        const val ONE_SKILL = """[{"skillId":124,"level":3,"years":1.5}]"""
        const val GOAL_JSON =
            """{"type":"STACK","label":"Kotlin + Spring Boot backend","targetSkillIds":[80],"minutesPerDay":30}"""
        const val VALID_BODY = """{"goal":$GOAL_JSON,"skills":$ONE_SKILL}"""
    }
}
