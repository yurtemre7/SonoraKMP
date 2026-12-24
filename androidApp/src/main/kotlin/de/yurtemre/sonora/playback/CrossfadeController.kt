package de.yurtemre.sonora.playback

import android.content.Context
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.PlayerMessage
import de.yurtemre.sonora.shared.audio.CrossfadePolicy
import de.yurtemre.sonora.shared.audio.CrossfadeStateMachine
import de.yurtemre.sonora.shared.model.Song
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Facts about the moment of a transition that [CrossfadePolicy.decide] needs and the player cannot tell. [inJam]: this
 * phone hosts or has joined a Jam; a host that moved on early would leave every guest behind by the overlap.
 */
data class CrossfadeConditions(val inJam: Boolean = false, val sleepTimerRemainingMs: Long? = null, val sectionRepeats: Boolean = false)

/**
 * EXPERIMENTAL overlapping crossfade (docs/AUDIO_DESIGN.md section 2, D-86); off unless [configure] enables it.
 *
 * The [primary] player stays the session player. For each natural transition that [CrossfadePolicy.decide] allows:
 *  - at T-(fade+5 s) a second, short-lived ExoPlayer (the tail) is built from the same factory with
 *    `handleAudioFocus = false`, the same audio session id and its own [AudioChain] ([AudioChain.forTail]: gain plus the same EQ, crossfeed and tail limiter as the main chain), holding the outgoing item clipped
 *    to its last fade+5 s, prepared paused; the tail gets the outgoing item's gain (ReplayGain and preamp);
 *  - at T-fade the tail seeks to the primary's position and plays, and the primary jumps to the next item
 *    (`seekToNextMediaItem`, reported as an early transition: [onEarlyTransition] lets the stats count the track as
 *    completed). Equal-power gains (sin in, cos out) are driven from the incoming item's position; then the tail is released.
 * Both points are scheduled with [ExoPlayer.createMessage] (no polling before the fade). Pause pauses both; any seek,
 * skip, queue replacement, error or switching the setting off aborts the plan, and the fade in progress ends at once.
 * Everything runs on the player's application thread.
 */
@OptIn(UnstableApi::class)
class CrossfadeController(
    private val context: Context,
    private val primary: ExoPlayer,
    private val volumes: VolumeComposer,
    private val fader: TransitionFader,
    private val scope: CoroutineScope,
    /** The song a queue item plays (null for placeholders: no crossfade). */
    private val songOf: (MediaItem) -> Song?,
    /** Linear gain (ReplayGain times preamp) the gain stage applies to an item. */
    private val gainOf: (MediaItem) -> Float,
    private val conditions: () -> CrossfadeConditions,
    /** true just before the early transition, false when it will not come after all. */
    private val onEarlyTransition: (Boolean) -> Unit,
) {
    private val machine = CrossfadeStateMachine()
    private var enabled = false
    private var fadeMs = 0L

    private var tail: ExoPlayer? = null
    private var tailStartMs = 0L
    private val messages = ArrayList<PlayerMessage>()
    private var rampJob: Job? = null

    /** Bumped on every plan change; a message of an older plan does nothing. */
    private var generation = 0

    /** True while [handOff] runs: the listener callbacks of our own seek must not abort the fade. */
    private var inHandOff = false

    private val primaryListener = object : Player.Listener {
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            if (!inHandOff) replan()
        }

        override fun onPositionDiscontinuity(old: Player.PositionInfo, new: Player.PositionInfo, reason: Int) {
            if (inHandOff) return
            if (reason == Player.DISCONTINUITY_REASON_SEEK || reason == Player.DISCONTINUITY_REASON_REMOVE) replan()
        }

        override fun onTimelineChanged(timeline: Timeline, reason: Int) {
            if (machine.isFading) return // a queue edit keeps the playing item; do not cut the fade
            if (reason == Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED) replan() else ensurePlanned()
        }

        override fun onPlaybackStateChanged(state: Int) {
            when (state) {
                Player.STATE_READY -> ensurePlanned()
                Player.STATE_ENDED, Player.STATE_IDLE -> cancelPlan()
            }
        }

        override fun onRepeatModeChanged(repeatMode: Int) { if (!machine.isFading) replan() }

        override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) { if (!machine.isFading) replan() }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            if (machine.isFading) tail?.playWhenReady = playWhenReady // pause pauses both
        }

        override fun onPlayerError(error: PlaybackException) = cancelPlan()
    }

    private val tailListener = object : Player.Listener {
        override fun onPlaybackStateChanged(state: Int) {
            if (state == Player.STATE_READY) machine.tailReady()
        }

        override fun onPlayerError(error: PlaybackException) = cancelPlan()
    }

    init {
        primary.addListener(primaryListener)
    }

    /** Enables or disables the overlap; [fadeSeconds] is the "fade between songs" length (0 = no overlap). */
    fun configure(enabled: Boolean, fadeSeconds: Int) {
        val newFade = fadeSeconds.coerceAtLeast(0) * 1000L
        if (enabled == this.enabled && newFade == fadeMs) return
        this.enabled = enabled
        fadeMs = newFade
        replan()
    }

    /** Something [conditions] reports changed in the middle of a song: a plan may be allowed now, or not any more. */
    fun onConditionsChanged() { if (!machine.isFading) replan() }

    fun release() {
        cancelPlan()
        primary.removeListener(primaryListener)
    }

    private fun ensurePlanned() {
        if (messages.isEmpty() && machine.phase == de.yurtemre.sonora.shared.audio.CrossfadePhase.Idle) plan()
    }

    private fun replan() {
        cancelPlan()
        plan()
    }

    /** Drops everything planned or running; a fade in progress ends at once and the fader takes the volume back. */
    private fun cancelPlan() {
        generation++
        messages.forEach { it.cancel() }
        messages.clear()
        rampJob?.cancel(); rampJob = null
        val wasFading = machine.isFading
        machine.abort()
        releaseTail()
        onEarlyTransition(false)
        if (wasFading) {
            volumes.transition = 1.0
            fader.suspended = false
        }
    }

    private fun plan() {
        if (!enabled || fadeMs <= 0L) return
        val index = primary.currentMediaItemIndex
        val nextIndex = primary.nextMediaItemIndex
        if (index == C.INDEX_UNSET || nextIndex == C.INDEX_UNSET || nextIndex == index) return
        val duration = primary.duration
        if (duration == C.TIME_UNSET || duration <= 0L) return // planned again once the duration is known
        if (!allowed(index, nextIndex)) return
        val schedule = CrossfadePolicy.schedule(duration, fadeMs)
        val position = primary.currentPosition
        if (position >= schedule.startFadeAtMs) return // too late for this track
        val token = generation
        if (position >= schedule.buildTailAtMs) buildTail(index, schedule.buildTailAtMs)
        else send(index, schedule.buildTailAtMs) { if (token == generation) buildTail(index, schedule.buildTailAtMs) }
        send(index, schedule.startFadeAtMs) { if (token == generation) startFade(index) }
    }

    private fun allowed(index: Int, nextIndex: Int): Boolean {
        val outgoing = songOf(primary.getMediaItemAt(index)) ?: return false
        val incoming = songOf(primary.getMediaItemAt(nextIndex))
        val c = conditions()
        return CrossfadePolicy.decide(
            fadeMs = fadeMs,
            outgoing = outgoing,
            incoming = incoming,
            repeatOne = primary.repeatMode == Player.REPEAT_MODE_ONE,
            inJam = c.inJam,
            sleepTimerRemainingMs = c.sleepTimerRemainingMs,
            sectionRepeats = c.sectionRepeats,
        ).overlap
    }

    private fun send(windowIndex: Int, positionMs: Long, action: () -> Unit) {
        val message = primary.createMessage { _, _ -> action() }
            .setLooper(Looper.getMainLooper())
            .setPosition(windowIndex, positionMs)
            .setDeleteAfterDelivery(true)
        messages += message
        message.send()
    }

    private fun buildTail(index: Int, startMs: Long) {
        if (index != primary.currentMediaItemIndex || !machine.tailBuilt()) return
        val item = primary.getMediaItemAt(index)
        val clip = item.clippingConfiguration
        // Positions of the primary are relative to the item's own clip (cue points), so the tail clip starts that far in.
        val tailItem = item.buildUpon()
            .setClippingConfiguration(clip.buildUpon().setStartPositionMs(clip.startPositionMs + startMs).build())
            .build()
        val chain = AudioChain.forTail()
        chain.gains.processor.setGain(gainOf(item), immediate = true)
        val player = PlayerFactory.create(context, handleAudioFocus = false, chain = chain)
        val session = primary.audioSessionId
        if (session != C.AUDIO_SESSION_ID_UNSET) player.setAudioSessionId(session)
        player.setAudioAttributes(primary.audioAttributes, false) // an alarm stays an alarm to the last note
        player.playbackParameters = primary.playbackParameters
        player.addListener(tailListener)
        player.setMediaItem(tailItem)
        player.playWhenReady = false
        player.prepare()
        tail = player
        tailStartMs = startMs
    }

    private fun startFade(index: Int) {
        val t = tail
        val nextIndex = primary.nextMediaItemIndex
        val count = primary.mediaItemCount
        if (
            t == null ||
            index != primary.currentMediaItemIndex ||
            index < 0 ||
            index >= count ||
            nextIndex == C.INDEX_UNSET ||
            nextIndex == index ||
            nextIndex < 0 ||
            nextIndex >= count ||
            !allowed(index, nextIndex) ||
            !machine.startFade()
        ) {
            cancelPlan() // tail not ready in time or conditions changed: an ordinary transition follows
            return
        }
        fader.suspended = true
        t.volume = tailVolume(0f)
        t.seekTo(CrossfadeStateMachine.tailPosition(primary.currentPosition, tailStartMs))
        t.playWhenReady = primary.playWhenReady
        inHandOff = true
        try {
            onEarlyTransition(true)
            primary.seekToNextMediaItem()
            volumes.transition = CrossfadePolicy.inGain(0f).toDouble() // before any audio of the new item arrives
        } finally {
            inHandOff = false
        }
        val token = generation
        rampJob = scope.launch {
            while (isActive && token == generation) {
                val progress = CrossfadeStateMachine.progress(primary.currentPosition, fadeMs)
                volumes.transition = CrossfadePolicy.inGain(progress).toDouble()
                t.volume = tailVolume(progress)
                if (progress >= 1f) {
                    finishFade()
                    break
                }
                delay(TICK_MS)
            }
        }
    }

    private fun tailVolume(progress: Float): Float = volumes.tail(CrossfadePolicy.outGain(progress))

    private fun finishFade() {
        generation++ // the ramp job ends itself; stale messages of the old plan stay dead
        messages.clear()
        machine.finish()
        releaseTail()
        rampJob = null
        volumes.transition = 1.0
        fader.suspended = false
        onEarlyTransition(false)
        plan() // the incoming item is the current one now
    }

    private fun releaseTail() {
        val t = tail ?: return
        tail = null
        t.removeListener(tailListener)
        t.release()
    }

    private companion object {
        const val TICK_MS = 40L
    }
}
