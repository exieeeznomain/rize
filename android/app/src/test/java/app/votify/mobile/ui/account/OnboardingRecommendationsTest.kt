package app.votify.mobile.ui.account

import app.votify.mobile.data.CustomPrefs
import app.votify.mobile.data.DeezerArtist
import app.votify.mobile.data.parseCustomPrefs
import app.votify.mobile.data.toJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class OnboardingRecommendationsTest {

    @Test
    fun mergeRecommendedArtistsDeduplicatesAndExcludesSelected() {
        val existing = listOf(
            DeezerArtist(id = 1, name = "The Weeknd"),
            DeezerArtist(id = 2, name = "Drake"),
            DeezerArtist(id = 3, name = "SZA"),
        )
        val related = listOf(
            DeezerArtist(id = 2, name = "Drake"),
            DeezerArtist(id = 4, name = "Frank Ocean"),
            DeezerArtist(id = 5, name = "Brent Faiyaz"),
        )

        val merged = mergeRecommendedArtists(
            existing = existing,
            related = related,
            selectedIds = setOf(1L),
            maxCount = 10,
        )

        assertEquals(listOf(2L, 4L, 5L, 3L), merged.map { it.id })
        assertFalse(merged.any { it.id == 1L })
    }

    @Test
    fun customPrefsPersistsPreferredArtists() {
        val artists = listOf("The Weeknd", "Arctic Monkeys", "Tame Impala")
        val encoded = CustomPrefs(preferredArtists = artists).toJson()
        val decoded = parseCustomPrefs(encoded)
        assertEquals(artists, decoded.preferredArtists)
    }
}
