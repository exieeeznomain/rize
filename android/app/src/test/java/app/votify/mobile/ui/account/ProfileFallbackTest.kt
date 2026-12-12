package app.votify.mobile.ui.account

import org.junit.Assert.assertEquals
import org.junit.Test

class ProfileFallbackTest {

    @Test
    fun resolveProfileFallbacksPrefersUsernameOverEmailPrefix() {
        val (name, handle) = resolveProfileFallbacks(
            username = "god",
            email = "somebody123@gmail.com",
        )
        assertEquals("god", name)
        assertEquals("god", handle)
    }

    @Test
    fun resolveProfileFallbacksStripsInvalidHandleCharsAndFallsBackToEmailWhenBlank() {
        val (nameOnlyEmail, handleOnlyEmail) = resolveProfileFallbacks(
            username = "",
            email = "Test.User@example.com",
        )
        assertEquals("test.user", nameOnlyEmail)
        assertEquals("testuser", handleOnlyEmail)

        val (cyrillicName, fallbackHandle) = resolveProfileFallbacks(
            username = "Иван",
            email = "ivan_dev@mail.ru",
        )
        assertEquals("Иван", cyrillicName)
        assertEquals("ivan_dev", fallbackHandle)
    }
}
