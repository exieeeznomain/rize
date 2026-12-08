package app.votify.mobile.player

import app.votify.mobile.data.CustomPrefs
import app.votify.mobile.data.parseCustomPrefs
import app.votify.mobile.data.toJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioEffectsAndDockTest {

    @Test
    fun safeHeadroomPreventsFullScaleVolumeBlast() {
        val extreme = listOf(12f, 12f, 10f, 8f, 0f, 0f, 0f, 4f, 6f, 8f)
        val compensated = AudioEffectsManager.applySafeHeadroom(extreme)

        assertEquals(10, compensated.size)
        assertTrue("Max band gain must be safely capped <= 6 dB", (compensated.maxOrNull() ?: 0f) <= 6f)
        assertTrue("Preamp compensation must pull 0 dB bands down to preserve headroom", compensated[4] < 0f)
    }

    @Test
    fun safePlayerVolumeAttenuatesWhenHeavyEffectsEnabled() {
        val flatVol = AudioEffectsManager.computeSafePlayerVolume(List(10) { 0f }, bassBoost = false, reverbPreset = "none")
        assertEquals(1.0f, flatVol, 0.001f)

        val heavyVol = AudioEffectsManager.computeSafePlayerVolume(
            bands = listOf(10f, 9f, 7f, 4f, 1f, 0f, 0f, 1f, 2f, 2f),
            bassBoost = true,
            reverbPreset = "hall",
        )
        assertTrue("Heavy effects volume must be safely attenuated (< 0.85f)", heavyVol in 0.75f..0.80f)
    }

    @Test
    fun customPrefsPersistsDockSettings() {
        val original = CustomPrefs(dockCornerRadius = 28, dockDim = 100, dockBlur = 42)
        val decoded = parseCustomPrefs(original.toJson())
        assertEquals(28, decoded.dockCornerRadius)
        assertEquals(100, decoded.dockDim)
        assertEquals(42, decoded.dockBlur)
    }
}
