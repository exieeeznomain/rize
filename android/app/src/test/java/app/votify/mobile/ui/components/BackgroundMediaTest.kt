package app.votify.mobile.ui.components

import app.votify.mobile.ui.settings.BackgroundFilter
import app.votify.mobile.ui.settings.BackgroundSortMode
import app.votify.mobile.ui.settings.filterAndSortBackgrounds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BackgroundMediaTest {

    @Test
    fun classifyBackgroundMediaDetectsVideoGifAndImages() {
        assertEquals(BackgroundMediaKind.VIDEO, classifyBackgroundMedia("/data/user/0/app/bg_1.mp4"))
        assertEquals(BackgroundMediaKind.VIDEO, classifyBackgroundMedia("https://cdn.example.com/loop.webm?token=abc"))
        assertEquals(BackgroundMediaKind.VIDEO, classifyBackgroundMedia("https://cdn.example.com/stream#video"))
        assertEquals(BackgroundMediaKind.VIDEO, classifyBackgroundMedia("https://cdn.example.com/media?mime=video/mp4"))
        assertTrue(isVideoBackground("/sdcard/clip.MOV"))

        assertEquals(BackgroundMediaKind.GIF, classifyBackgroundMedia("https://example.com/anim.gif?size=full"))
        assertEquals(BackgroundMediaKind.GIF, classifyBackgroundMedia("/data/bg.webp"))
        assertFalse(isVideoBackground("https://example.com/anim.gif"))

        assertEquals(BackgroundMediaKind.IMAGE, classifyBackgroundMedia("https://example.com/wall.jpg"))
        assertEquals(BackgroundMediaKind.IMAGE, classifyBackgroundMedia("/data/bg.png"))
    }

    @Test
    fun resolveBackgroundExtensionMapsVideoAndImageMimeTypes() {
        assertEquals("mp4", resolveBackgroundExtension("video/mp4", null))
        assertEquals("mov", resolveBackgroundExtension("video/quicktime", null))
        assertEquals("webm", resolveBackgroundExtension("video/webm", null))
        assertEquals("mp4", resolveBackgroundExtension("video/x-msvideo", null))
        assertEquals("gif", resolveBackgroundExtension("image/gif", null))
        assertEquals("webp", resolveBackgroundExtension("image/webp", null))
        assertEquals("png", resolveBackgroundExtension("image/png", null))
        assertEquals("jpg", resolveBackgroundExtension("image/jpeg", null))
        assertEquals("jpg", resolveBackgroundExtension(null, null))
    }

    @Test
    fun computeCenterCropScalePreservesAspectRatioWithoutDistortion() {
        val landscapeOnPortrait = computeCenterCropScale(viewWidth = 1080f, viewHeight = 2400f, videoWidth = 1920f, videoHeight = 1080f)
        assertTrue(landscapeOnPortrait.scaleX > 3.9f)
        assertEquals(1f, landscapeOnPortrait.scaleY, 0.001f)

        val portraitOnSquare = computeCenterCropScale(viewWidth = 500f, viewHeight = 500f, videoWidth = 1080f, videoHeight = 1920f)
        assertEquals(1f, portraitOnSquare.scaleX, 0.001f)
        assertTrue(portraitOnSquare.scaleY > 1.7f)

        val degenerate = computeCenterCropScale(0f, 500f, 1920f, 1080f)
        assertEquals(1f, degenerate.scaleX, 0.001f)
        assertEquals(1f, degenerate.scaleY, 0.001f)
    }

    @Test
    fun filterAndSortBackgroundsSupportsPhotosMotionAndOrdering() {
        val items = listOf(
            "https://example.com/b.jpg",
            "https://example.com/clip.mp4",
            "https://example.com/anim.gif",
            "https://example.com/a.png",
        )
        assertEquals(listOf("https://example.com/b.jpg", "https://example.com/a.png"), filterAndSortBackgrounds(items, BackgroundFilter.PHOTOS, BackgroundSortMode.RECENT, reversed = false))
        assertEquals(listOf("https://example.com/clip.mp4", "https://example.com/anim.gif"), filterAndSortBackgrounds(items, BackgroundFilter.MOTION, BackgroundSortMode.RECENT, reversed = false))

        val sortedAll = filterAndSortBackgrounds(items, BackgroundFilter.ALL, BackgroundSortMode.TYPE_AND_NAME, reversed = false)
        assertEquals("https://example.com/clip.mp4", sortedAll[0])
        assertEquals("https://example.com/anim.gif", sortedAll[1])
        assertEquals("https://example.com/a.png", sortedAll[2])
        assertEquals("https://example.com/b.jpg", sortedAll[3])
    }
}
