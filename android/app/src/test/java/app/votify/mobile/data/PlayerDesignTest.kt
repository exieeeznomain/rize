package app.votify.mobile.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerDesignTest {

    @Test
    fun defaultPlayerDesignIsStockRize() {
        val prefs = CustomPrefs()
        assertEquals(PlayerDesign.Rize.key, prefs.playerDesign)
        assertEquals(PlayerDesign.Rize, PlayerDesign.fromKey(prefs.playerDesign))
    }

    @Test
    fun fromKeyResolvesAllDesignsAndFallbacks() {
        assertEquals(PlayerDesign.Rize, PlayerDesign.fromKey("rize"))
        assertEquals(PlayerDesign.Spotisy, PlayerDesign.fromKey("spotisy"))
        assertEquals(PlayerDesign.Spotisy, PlayerDesign.fromKey("  SPOTISY "))
        assertEquals(PlayerDesign.Pixel, PlayerDesign.fromKey("pixel"))
        assertEquals(PlayerDesign.Pixel, PlayerDesign.fromKey("PIXEL"))

        // Legacy and unknown keys gracefully fall back to stock RIZE
        assertEquals(PlayerDesign.Rize, PlayerDesign.fromKey("new"))
        assertEquals(PlayerDesign.Rize, PlayerDesign.fromKey("old"))
        assertEquals(PlayerDesign.Rize, PlayerDesign.fromKey("classic"))
        assertEquals(PlayerDesign.Rize, PlayerDesign.fromKey(null))
        assertEquals(PlayerDesign.Rize, PlayerDesign.fromKey(""))
        assertEquals(PlayerDesign.Rize, PlayerDesign.fromKey("unknown_style"))
    }

    @Test
    fun eachDesignMapsToUniqueAssetUrl() {
        val urls = PlayerDesign.entries.map { it.assetUrl }
        assertEquals(urls.size, urls.toSet().size)
        assertTrue(PlayerDesign.Rize.assetUrl.endsWith("/player.html"))
        assertTrue(PlayerDesign.Spotisy.assetUrl.endsWith("/player-spotisy.html"))
        assertTrue(PlayerDesign.Pixel.assetUrl.endsWith("/player-pixel.html"))
        assertTrue(PlayerDesign.AppleMusic.assetUrl.endsWith("/player-apple-music.html"))
    }

    @Test
    fun customPrefsPersistsPlayerDesignInJson() {
        for (design in PlayerDesign.entries) {
            val encoded = CustomPrefs(playerDesign = design.key).toJson()
            val decoded = parseCustomPrefs(encoded)
            assertEquals(design.key, decoded.playerDesign)
            assertEquals(design, PlayerDesign.fromKey(decoded.playerDesign))
        }
    }
}
