package com.proxify.upskill.skills.gap.api

import com.ninjasquad.springmockk.MockkBean
import com.proxify.upskill.skills.catalog.GoalType
import com.proxify.upskill.skills.gap.GapAnalysisService
import com.proxify.upskill.skills.gap.GapResult
import com.proxify.upskill.skills.gap.GapStep
import com.proxify.upskill.skills.profile.LearningGoal
import com.proxify.upskill.skills.profile.ProfileNotFoundException
import com.proxify.upskill.skills.profile.ProfileService
import com.proxify.upskill.skills.profile.SkillAssessment
import com.proxify.upskill.skills.profile.SkillProfile
import io.mockk.every
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import java.time.Instant
import java.util.UUID

@WebMvcTest(GapAnalysisController::class)
class GapAnalysisApiWebMvcTest {
    @Autowired
    private lateinit var mockMvc: MockMvc

    @MockkBean
    private lateinit var profileService: ProfileService

    @MockkBean
    private lateinit var gapAnalysisService: GapAnalysisService

    @Test
    fun `gaps are returned as four lists of step id and reason`() {
        every { profileService.get(PROFILE_ID) } returns storedProfile()
        every { gapAnalysisService.analyse(any()) } returns
            GapResult(
                required = listOf(GapStep("kotlin-null-safety", "Your goal targets Kotlin, which this step teaches.")),
                known = listOf(GapStep("kotlin-null-safety", "You rate TypeScript 3/5, which covers null safety.")),
                skippable = listOf(GapStep("kotlin-collections-basics", "You rate Python 4/5, equivalent coverage.")),
                missing = listOf(GapStep("kotlin-generics", "You have no Kotlin skill at level 3 or above.")),
            )

        mockMvc
            .perform(get("/api/profiles/$PROFILE_ID/gaps"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.required[0].stepId").value("kotlin-null-safety"))
            .andExpect(jsonPath("$.known[0].reason").exists())
            .andExpect(jsonPath("$.skippable[0].stepId").value("kotlin-collections-basics"))
            .andExpect(jsonPath("$.missing[0].reason").value("You have no Kotlin skill at level 3 or above."))
    }

    @Test
    fun `an unknown profile id gives the shared not-found problem`() {
        every { profileService.get(PROFILE_ID) } throws ProfileNotFoundException(PROFILE_ID)

        mockMvc
            .perform(get("/api/profiles/$PROFILE_ID/gaps"))
            .andExpect(status().isNotFound)
            .andExpect(jsonPath("$.title").value("Profile not found"))
            .andExpect(jsonPath("$.profileId").value(PROFILE_ID.toString()))
    }

    private fun storedProfile(): SkillProfile =
        SkillProfile(
            id = PROFILE_ID,
            createdAt = Instant.parse("2025-01-01T00:00:00Z"),
            goal = LearningGoal(GoalType.STACK, "Kotlin + Spring Boot backend", listOf(124, 80), 45),
            skills = listOf(SkillAssessment(skillId = 124, level = 3, years = 1.0)),
        )
}

private val PROFILE_ID: UUID = UUID.fromString("3f1b1d2e-8c9a-4a1b-9f0e-2c3d4e5f6a7b")
