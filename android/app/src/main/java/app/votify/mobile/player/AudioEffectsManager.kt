package app.votify.mobile.player

import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer
import android.media.audiofx.PresetReverb
import android.util.Log
import androidx.media3.common.AuxEffectInfo
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Manages native audio effects (PresetReverb for atmospheric "Slowed + Reverb" soundstage,
 * BassBoost for deep club/subwoofer bass, and Equalizer) synchronized with ExoPlayer's audio session.
 */
@UnstableApi
object AudioEffectsManager {
    private const val TAG = "AudioEffectsManager"

    private var player: ExoPlayer? = null
    private var presetReverb: PresetReverb? = null
    private var bassBoost: BassBoost? = null
    private var equalizer: Equalizer? = null
    private var loudness: LoudnessEnhancer? = null
    private var normalizationEnabled: Boolean = false
    private var currentAudioSessionId: Int = C.AUDIO_SESSION_ID_UNSET

    private val _reverbPreset = MutableStateFlow("none")
    val reverbPreset: StateFlow<String> = _reverbPreset.asStateFlow()

    private val _bassBoostEnabled = MutableStateFlow(false)
    val bassBoostEnabled: StateFlow<Boolean> = _bassBoostEnabled.asStateFlow()

    private val _equalizerBands = MutableStateFlow(listOf(0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f))
    val equalizerBands: StateFlow<List<Float>> = _equalizerBands.asStateFlow()

    fun attachPlayer(exoPlayer: ExoPlayer) {
        player = exoPlayer
        currentAudioSessionId = exoPlayer.audioSessionId
        applyEffects()
    }

    fun onAudioSessionIdChanged(audioSessionId: Int) {
        currentAudioSessionId = audioSessionId
        releaseBass()
        releaseEqualizer()
        releaseLoudness()
        applyBassBoost()
        applyEqualizer()
        applyNormalization()
    }

    fun detachPlayer() {
        runCatching { player?.clearAuxEffectInfo() }
        player = null
        releaseReverb()
        releaseBass()
        releaseEqualizer()
    }

    fun setReverb(preset: String) {
        if (_reverbPreset.value == preset) return
        _reverbPreset.value = preset
        applyReverb()
        updateSafeOutputVolume()
    }

    fun setBassBoost(enabled: Boolean) {
        if (_bassBoostEnabled.value == enabled) return
        _bassBoostEnabled.value = enabled
        applyBassBoost()
        updateSafeOutputVolume()
    }

    fun setEqualizerBands(bands: List<Float>) {
        val clamped = bands.take(10).map { it.coerceIn(-12f, 12f) }
        if (_equalizerBands.value == clamped) return
        _equalizerBands.value = clamped
        applyEqualizer()
        updateSafeOutputVolume()
    }

    /**
     * Prevents sudden loudness jumps when BassBoost / Reverb / heavy EQ are toggled
     * by gently keeping headroom on ExoPlayer's output gain.
     */
    private fun updateSafeOutputVolume() {
        val p = player ?: return
        val targetVol = computeSafePlayerVolume(
            bands = _equalizerBands.value,
            bassBoost = _bassBoostEnabled.value,
            reverbPreset = _reverbPreset.value,
        )
        runCatching { p.volume = targetVol }
    }

    /**
     * Нормализация громкости (Настройки → Аудио). Реально усиливает тихие места:
     * LoudnessEnhancer поднимает уровень на фиксированную величину в миллибелах.
     */
    fun setNormalization(enabled: Boolean) {
        normalizationEnabled = enabled
        applyNormalization()
    }

    private fun applyNormalization() {
        val sessionId = currentAudioSessionId
        if (!normalizationEnabled || sessionId == C.AUDIO_SESSION_ID_UNSET || sessionId <= 0) {
            runCatching { loudness?.enabled = false }
            return
        }
        runCatching {
            if (loudness == null) loudness = LoudnessEnhancer(sessionId)
            loudness?.let { le ->
                // 600 мБ ≈ заметная, но не искажающая прибавка громкости.
                le.setTargetGain(600)
                le.enabled = true
            }
        }.onFailure { e ->
            Log.w(TAG, "Failed to apply LoudnessEnhancer: ${e.message}")
        }
    }

    private fun applyEffects() {
        applyReverb()
        applyBassBoost()
        applyEqualizer()
        applyNormalization()
        updateSafeOutputVolume()
    }

    private fun applyReverb() {
        val p = player ?: return
        val preset = _reverbPreset.value
        if (preset == "none") {
            runCatching {
                p.clearAuxEffectInfo()
                presetReverb?.enabled = false
            }
            return
        }

        runCatching {
            if (presetReverb == null) {
                presetReverb = PresetReverb(0, 0)
            }
            presetReverb?.let { reverb ->
                val (presetCode, sendLevel) = when (preset) {
                    "hall" -> PresetReverb.PRESET_LARGEHALL to 0.48f
                    "room" -> PresetReverb.PRESET_LARGEROOM to 0.34f
                    "plate" -> PresetReverb.PRESET_PLATE to 0.40f
                    else -> PresetReverb.PRESET_MEDIUMHALL to 0.38f
                }
                reverb.preset = presetCode
                reverb.enabled = true
                // Keep aux send level moderate (<= 0.48f instead of 1.0f) to prevent HAL clipping blasts
                p.setAuxEffectInfo(AuxEffectInfo(reverb.id, sendLevel))
            }
        }.onFailure { e ->
            Log.w(TAG, "Failed to apply PresetReverb ($preset): ${e.message}")
        }
    }

    private fun applyBassBoost() {
        val sessionId = currentAudioSessionId
        val enabled = _bassBoostEnabled.value
        if (!enabled || sessionId == C.AUDIO_SESSION_ID_UNSET || sessionId <= 0) {
            runCatching {
                bassBoost?.setStrength(0.toShort())
                bassBoost?.enabled = false
            }
            return
        }

        runCatching {
            if (bassBoost == null) {
                bassBoost = BassBoost(0, sessionId)
            }
            bassBoost?.let { bb ->
                if (bb.strengthSupported) {
                    // Musical 420/1000 bass boost instead of 1000/1000 full-scale clipping blast
                    bb.setStrength(420.toShort())
                }
                bb.enabled = true
            }
        }.onFailure { e ->
            Log.w(TAG, "Failed to apply BassBoost: ${e.message}")
        }
    }

    private fun applyEqualizer() {
        val sessionId = currentAudioSessionId
        if (sessionId == C.AUDIO_SESSION_ID_UNSET || sessionId <= 0) {
            runCatching { equalizer?.enabled = false }
            return
        }
        val rawBands = _equalizerBands.value
        val isFlat = rawBands.all { kotlin.math.abs(it) < 0.05f }
        val compensatedBands = applySafeHeadroom(rawBands)

        runCatching {
            if (equalizer == null) {
                equalizer = Equalizer(0, sessionId).apply {
                    // Zero all bands before enabling to prevent initialization pop
                    for (b in 0 until numberOfBands.toInt()) {
                        setBandLevel(b.toShort(), 0.toShort())
                    }
                }
            }
            equalizer?.let { eq ->
                val numBands = eq.numberOfBands.toInt()
                if (numBands > 0) {
                    val bandRange = eq.bandLevelRange // [min, max] in millibels (e.g. -1500..1500)
                    // Clamp to safe +-900 mB (+-9 dB) so hardware DSP never clips
                    val minMb = bandRange[0].toInt().coerceAtLeast(-900)
                    val maxMb = bandRange[1].toInt().coerceAtMost(900)
                    val userFreqs = floatArrayOf(32f, 64f, 125f, 250f, 500f, 1000f, 2000f, 4000f, 8000f, 16000f)
                    for (b in 0 until numBands) {
                        val centerFreqHz = eq.getCenterFreq(b.toShort()) / 1000f
                        val gainDb = if (isFlat) 0f else interpolateGain(centerFreqHz, userFreqs, compensatedBands)
                        val millibels = (gainDb * 100).toInt().coerceIn(minMb, maxMb).toShort()
                        if (eq.getBandLevel(b.toShort()) != millibels) {
                            eq.setBandLevel(b.toShort(), millibels)
                        }
                    }
                    // Keep EQ smoothly engaged once created to avoid AudioFlinger bypass/enable pop
                    if (!eq.enabled && !isFlat) {
                        eq.enabled = true
                    }
                }
            }
        }.onFailure { e ->
            Log.w(TAG, "Failed to apply Equalizer: ${e.message}")
        }
    }

    /**
     * Auto-headroom compensation: prevents digital clipping and sudden volume spikes
     * by subtracting 65% of the peak positive boost across all bands and clamping to [-9, +9] dB.
     */
    internal fun applySafeHeadroom(bands: List<Float>): List<Float> {
        if (bands.isEmpty()) return emptyList()
        val clamped = bands.map { it.coerceIn(-9f, 9f) }
        val maxBoost = clamped.maxOrNull()?.coerceAtLeast(0f) ?: 0f
        val preampOffset = if (maxBoost > 1.5f) -(maxBoost * 0.65f) else 0f
        return clamped.map { (it + preampOffset).coerceIn(-9f, 6f) }
    }

    /**
     * Computes a safe ExoPlayer output volume multiplier (0.78..1.0) so enabling
     * BassBoost or Reverb never causes an ear-piercing loudness spike.
     */
    internal fun computeSafePlayerVolume(
        bands: List<Float>,
        bassBoost: Boolean,
        reverbPreset: String,
    ): Float {
        var vol = 1.0f
        if (bassBoost) vol -= 0.12f
        if (reverbPreset != "none") vol -= 0.08f
        val maxBoost = bands.maxOrNull()?.coerceAtLeast(0f) ?: 0f
        if (maxBoost > 4f) vol -= 0.05f
        return vol.coerceIn(0.75f, 1.0f)
    }

    private fun interpolateGain(freq: Float, freqs: FloatArray, gains: List<Float>): Float {
        if (freq <= freqs.first()) return gains.firstOrNull() ?: 0f
        if (freq >= freqs.last()) return gains.lastOrNull() ?: 0f
        for (i in 0 until freqs.size - 1) {
            if (freq >= freqs[i] && freq <= freqs[i + 1]) {
                val denom = (kotlin.math.ln(freqs[i + 1]) - kotlin.math.ln(freqs[i])).coerceAtLeast(0.001f)
                val t = (kotlin.math.ln(freq) - kotlin.math.ln(freqs[i])) / denom
                val g0 = gains.getOrElse(i) { 0f }
                val g1 = gains.getOrElse(i + 1) { 0f }
                return g0 + t.toFloat() * (g1 - g0)
            }
        }
        return 0f
    }

    private fun releaseReverb() {
        runCatching {
            presetReverb?.enabled = false
            presetReverb?.release()
        }
        presetReverb = null
    }

    private fun releaseBass() {
        runCatching {
            bassBoost?.enabled = false
            bassBoost?.release()
        }
        bassBoost = null
    }

    private fun releaseEqualizer() {
        runCatching {
            equalizer?.enabled = false
            equalizer?.release()
        }
        equalizer = null
    }

    private fun releaseLoudness() {
        runCatching {
            loudness?.enabled = false
            loudness?.release()
        }
        loudness = null
    }
}
