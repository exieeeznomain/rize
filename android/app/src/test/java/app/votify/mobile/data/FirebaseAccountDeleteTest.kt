package app.votify.mobile.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FirebaseAccountDeleteTest {

    @Test
    fun parseAuthLookupInfoExtractsLastLoginAndProviders() {
        val jsonStr = """
            {
              "users": [
                {
                  "localId": "uid_123",
                  "lastLoginAt": "1765400000000",
                  "providerUserInfo": [
                    { "providerId": "password" },
                    { "providerId": "google.com" }
                  ]
                }
              ]
            }
        """.trimIndent()

        val root = Json.parseToJsonElement(jsonStr).jsonObject
        val info = FirebaseRest.parseAuthLookupInfo(root)

        assertNotNull(info)
        assertEquals(1765400000000L, info!!.lastLoginAtMs)
        assertEquals(setOf("password", "google.com"), info.providers)
    }

    @Test
    fun requiresRecentReauthChecksFourMinuteThreshold() {
        val now = 1_000_000_000L
        assertFalse(FirebaseRest.requiresRecentReauth(lastLoginAtMs = now - 60_000L, nowMs = now))
        assertTrue(FirebaseRest.requiresRecentReauth(lastLoginAtMs = now - 5 * 60_000L, nowMs = now))
        assertFalse(FirebaseRest.requiresRecentReauth(lastLoginAtMs = 0L, nowMs = now))
    }
}
