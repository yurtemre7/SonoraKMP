package de.yurtemre.sonora.playback

import android.media.audiofx.Equalizer
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import de.yurtemre.sonora.shared.audio.EqGains
import de.yurtemre.sonora.shared.audio.SpeedPresets
import de.yurtemre.sonora.shared.audio.eq.AutoEqParser
import de.yurtemre.sonora.shared.audio.eq.EqProfile
import de.yurtemre.sonora.shared.model.AppSettings
import de.yurtemre.sonora.shared.model.EqMode
import de.yurtemre.sonora.shared.model.SongEffects
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * PLAY-12..16: Equalizer bound to the player's audio session (recreated on change) and speed/pitch via
 * [PlaybackParameters]. All EQ errors are swallowed; [isEqualizerSupported] becomes false when creation fails.
 */
@OptIn(UnstableApi::class)
class AudioEffects(
    private val player: ExoPlayer,
    private val settings: Flow<AppSettings>,
    private val scope: CoroutineScope,
    private val parametric: ParametricEqProcessor = ParametricEqProcessor.shared,
) {
    private val _isEqualizerSupported = MutableStateFlow(true)
    val isEqualizerSupported: StateFlow<Boolean> = _isEqualizerSupported.asStateFlow()

    private val _bandCount = MutableStateFlow(0)
    /** Number of device EQ bands (0 until created). */
    val bandCount: StateFlow<Int> = _bandCount.asStateFlow()

    /** Device EQ band layout (centers in Hz, level range in mB); null until created. */
    data class EqInfo(val centersHz: List<Int>, val minMb: Int, val maxMb: Int)

    private val _eqInfo = MutableStateFlow<EqInfo?>(null)
    val eqInfo: StateFlow<EqInfo?> = _eqInfo.asStateFlow()

    private val _isParametricEqActive = MutableStateFlow(false)
    val isParametricEqActive: StateFlow<Boolean> = _isParametricEqActive.asStateFlow()

    private var equalizer: Equalizer? = null
    private var current: AppSettings? = null
    private var job: Job? = null

    private val analyticsListener = object : AnalyticsListener {
        override fun onAudioSessionIdChanged(eventTime: AnalyticsListener.EventTime, audioSessionId: Int) {
            recreate(audioSessionId)
        }
    }

    fun start() {
        if (job != null) return
        player.addAnalyticsListener(analyticsListener)
        recreate(player.audioSessionId)
        job = scope.launch { settings.collect { apply(it) } }
    }

    /** Releases the equalizer and stops observing. */
    fun stop() {
        job?.cancel(); job = null
        player.removeAnalyticsListener(analyticsListener)
        parametric.profile = EqProfile()
        _isParametricEqActive.value = false
        releaseEq()
    }

    /**
     * Jam guest: play at the host's (speed, pitch) whatever the settings say, so the user's own effect stays out of
     * the Jam; null outside a Jam. The guest never changes the rate to chase the host's position.
     */
    var mirrorRate: Pair<Float, Float>? = null
        set(value) { field = value; reapplySpeed() }

    /** Effects saved for the current song, played instead of the ones in the settings; null = none (PLAY-33). */
    var songEffects: SongEffects? = null
        set(value) {
            if (field == value) return
            field = value
            current?.let { applySpeed(it); applyEq(it) }
        }

    /** Re-apply speed/pitch (call per track, PLAY-13). */
    fun reapplySpeed() { current?.let(::applySpeed) }

    private fun recreate(sessionId: Int) {
        releaseEq()
        if (sessionId == C.AUDIO_SESSION_ID_UNSET) return
        equalizer = try {
            Equalizer(0, sessionId).also {
                _bandCount.value = it.numberOfBands.toInt()
                val r = it.bandLevelRange
                _eqInfo.value = EqInfo(List(it.numberOfBands.toInt()) { b -> it.getCenterFreq(b.toShort()) / 1000 }, r[0].toInt(), r[1].toInt())
                _isEqualizerSupported.value = true
            }
        } catch (t: Throwable) {
            _isEqualizerSupported.value = false
            _eqInfo.value = null // do not keep the band layout of an equalizer that no longer exists
            _bandCount.value = 0
            null
        }
        current?.let(::applyEq)
    }

    private fun releaseEq() {
        try { equalizer?.release() } catch (_: Throwable) {}
        equalizer = null
    }

    private fun apply(s: AppSettings) {
        current = s
        applySpeed(s)
        applyParametric(s)
        applyEq(s)
    }

    /** Pushes the stored AutoEQ profile to the processor; an off switch or empty profile is a flat profile (inactive). A profile without a
     * `Preamp:` line gets the auto preamp so its boosts cannot clip. */
    private fun applyParametric(s: AppSettings) {
        _isParametricEqActive.value = s.parametricEqEnabled
        parametric.profile = if (s.parametricEqEnabled) AutoEqParser.parseForPlayback(s.parametricEqProfile.orEmpty()) else EqProfile()
    }

    private fun applySpeed(settings: AppSettings) {
        val s = songEffects?.applyTo(settings) ?: settings
        val (speed, pitch) = mirrorRate?.let { (s, p) -> s.toDouble() to p.toDouble() } ?: SpeedPresets.playbackParameters(
            s.mfxPreset,
            SpeedPresets.clampSpeed(s.speed),
            SpeedPresets.clampPitch(s.pitch),
        )
        val params = PlaybackParameters(speed.toFloat(), pitch.toFloat())
        if (player.playbackParameters != params) player.playbackParameters = params
        SpectrumBus.shared.speed = params.speed
    }

    private fun applyEq(settings: AppSettings) {
        val eq = equalizer ?: return
        val s = songEffects?.applyTo(settings) ?: settings
        try {
            val mode = EqGains.mode(
                s.mfxLofiEnabled, s.mfxReverbEnabled, s.mfxBassBoostEnabled, s.mfxCustomEqEnabled, s.parametricEqEnabled,
            )
            // Parametric wins: the platform Equalizer is switched off so the two never stack.
            if (mode == EqMode.Off || mode == EqMode.Parametric) { eq.enabled = false; return }
            val range = eq.bandLevelRange
            val min = range[0] / 100.0
            val max = range[1] / 100.0
            val n = eq.numberOfBands.toInt()
            val centers = List(n) { eq.getCenterFreq(it.toShort()) / 1000.0 }
            val gains = EqGains.bandGains(mode, centers, min, max, s.bluetoothMfxPatch, s.mfxCustomEqGains)
            gains.forEachIndexed { i, g -> if (g != null) eq.setBandLevel(i.toShort(), EqGains.toMillibels(g)) }
            eq.enabled = true
        } catch (_: Throwable) {
        }
    }
}
