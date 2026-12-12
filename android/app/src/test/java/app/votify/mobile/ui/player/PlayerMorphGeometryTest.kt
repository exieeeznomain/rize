package app.votify.mobile.ui.player

import androidx.compose.ui.graphics.Color
import app.votify.mobile.data.PlayerDesign
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerMorphGeometryTest {

    @Test
    fun lerpMorphRectInterpolatesAndClampsBounds() {
        val mini = MorphRect(left = 40f, top = 2100f, width = 1000f, height = 204f, cornerRadius = 102f)
        val full = MorphRect(left = 0f, top = 0f, width = 1080f, height = 2400f, cornerRadius = 0f)

        assertEquals(mini, lerpMorphRect(mini, full, -0.5f))
        assertEquals(full, lerpMorphRect(mini, full, 1.5f))

        val mid = lerpMorphRect(mini, full, 0.5f)
        assertEquals(20f, mid.left, 0.01f)
        assertEquals(1050f, mid.top, 0.01f)
        assertEquals(1040f, mid.width, 0.01f)
        assertEquals(1302f, mid.height, 0.01f)
        assertEquals(51f, mid.cornerRadius, 0.01f)
    }

    @Test
    fun computeMiniArtworkMorphRectCentersCircleInsidePill() {
        val mini = MorphRect(left = 42f, top = 1900f, width = 996f, height = 204f, cornerRadius = 102f)
        val art = computeMiniArtworkMorphRect(miniRect = mini, startPaddingPx = 36f, artworkSizePx = 156f)

        assertEquals(78f, art.left, 0.01f)
        assertEquals(1924f, art.top, 0.01f)
        assertEquals(156f, art.width, 0.01f)
        assertEquals(156f, art.height, 0.01f)
        assertEquals(78f, art.cornerRadius, 0.01f)
    }

    @Test
    fun computeFullArtworkMorphRectMatchesRizeAndCardDesigns() {
        val rizeArt = computeFullArtworkMorphRect(
            rootWidthPx = 1080f,
            rootHeightPx = 2400f,
            statusBarTopPx = 96f,
            density = 3f,
            design = PlayerDesign.Rize,
        )
        assertEquals(0f, rizeArt.left, 0.01f)
        assertEquals(96f, rizeArt.top, 0.01f)
        assertEquals(1080f, rizeArt.width, 0.01f)
        assertEquals(0f, rizeArt.cornerRadius, 0.01f)
        assertTrue(rizeArt.height in 1020f..1485f)

        val pixelArt = computeFullArtworkMorphRect(
            rootWidthPx = 1080f,
            rootHeightPx = 2400f,
            statusBarTopPx = 96f,
            density = 3f,
            design = PlayerDesign.Pixel,
        )
        assertEquals(pixelArt.width, pixelArt.height, 0.01f)
        assertEquals(60f, pixelArt.cornerRadius, 0.01f)
        assertTrue(pixelArt.left > 0f)
    }

    @Test
    fun extractTopGradientColorParsesRgbAndFallsBackSafely() {
        assertEquals(
            Color(42, 84, 126),
            extractTopGradientColor("linear-gradient(180deg, rgb(42, 84, 126) 0%, rgb(17, 34, 50) 48%, rgb(10, 10, 12) 100%)"),
        )
        assertEquals(Color(0xFF16161A), extractTopGradientColor(null))
        assertEquals(Color(0xFF16161A), extractTopGradientColor("invalid"))
    }
}
