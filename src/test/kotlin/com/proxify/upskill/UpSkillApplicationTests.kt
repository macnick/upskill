package com.proxify.upskill

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.ApplicationContext

@SpringBootTest
class UpSkillApplicationTests(
    private val context: ApplicationContext,
) {
    @Test
    fun contextLoads() {
        assertThat(context.getBean(UpSkillApplication::class.java)).isNotNull()
    }
}
