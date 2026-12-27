package app.votify.mobile.ui.home

import app.votify.mobile.data.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WaveFallbackTest {
    @Test fun downloadedTracksLeadWithoutLosingCachedOrder() {
        val result = waveFallback(
            cached = listOf(Track("a"), Track("b")),
            recent = listOf(Track("b"), Track("c")),
            favorites = listOf(Track("d"), Track("c"), Track(" ")),
            downloaded = setOf("d", "c")
        )
        assertEquals(listOf("c", "d", "a", "b"), result.map { it.id })
    }

    @Test fun emptyLibraryStaysEmptyAndLargeLibraryIsBounded() {
        assertTrue(waveFallback(emptyList(), emptyList(), emptyList(), emptySet()).isEmpty())
        val favorites = (0..50).map { Track(it.toString()) }
        val result = waveFallback(emptyList(), emptyList(), favorites, setOf("50"))
        assertEquals(24, result.size)
        assertEquals("50", result.first().id)
    }
}
