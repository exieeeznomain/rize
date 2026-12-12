package app.votify.mobile.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UsernameAvailabilityTest {

    @Test
    fun normalizeAndValidateHandles() {
        assertEquals("exie_1", FirebaseRest.normalizeHandle("  @Exie_1 "))
        assertTrue(FirebaseRest.isValidHandle("exie_1"))
        assertFalse(FirebaseRest.isValidHandle("ab"))
        assertFalse(FirebaseRest.isValidHandle("bad-name"))
        assertFalse(FirebaseRest.isValidHandle("a".repeat(21)))
    }

    @Test
    fun classifyUsernameGetResultNeverTreatsForbiddenAsAvailable() {
        assertEquals(
            UsernameAvailability.UNKNOWN,
            FirebaseRest.classifyUsernameGetResult(
                httpCode = 403,
                ownerUid = null,
                excludeUid = null,
                conflictInCollections = false,
                queryHttpCode = 403,
            ),
        )
        assertEquals(
            UsernameAvailability.UNKNOWN,
            FirebaseRest.classifyUsernameGetResult(
                httpCode = 404,
                ownerUid = null,
                excludeUid = null,
                conflictInCollections = false,
                queryHttpCode = 403,
            ),
        )
    }

    @Test
    fun classifyUsernameGetResultDistinguishesOwnTakenAndAvailable() {
        assertEquals(
            UsernameAvailability.OWN,
            FirebaseRest.classifyUsernameGetResult(
                httpCode = 200,
                ownerUid = "uid_me",
                excludeUid = "uid_me",
                conflictInCollections = false,
                queryHttpCode = 200,
            ),
        )
        assertEquals(
            UsernameAvailability.TAKEN,
            FirebaseRest.classifyUsernameGetResult(
                httpCode = 200,
                ownerUid = "uid_me",
                excludeUid = null,
                conflictInCollections = false,
                queryHttpCode = 200,
            ),
        )
        assertEquals(
            UsernameAvailability.TAKEN,
            FirebaseRest.classifyUsernameGetResult(
                httpCode = 404,
                ownerUid = null,
                excludeUid = "uid_other",
                conflictInCollections = true,
                queryHttpCode = 200,
            ),
        )
        assertEquals(
            UsernameAvailability.AVAILABLE,
            FirebaseRest.classifyUsernameGetResult(
                httpCode = 404,
                ownerUid = null,
                excludeUid = "uid_other",
                conflictInCollections = false,
                queryHttpCode = 200,
            ),
        )
    }
}
