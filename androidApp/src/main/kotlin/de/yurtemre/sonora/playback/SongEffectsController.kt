package de.yurtemre.sonora.playback

import de.yurtemre.sonora.playback.api.SongEffectsStatus
import de.yurtemre.sonora.shared.model.AppSettings
import de.yurtemre.sonora.shared.model.QueueEntry
import de.yurtemre.sonora.shared.model.SongEffects
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

/** What the current song plays with: [effects] in place of the queue's, or null for the queue's own. */
data class SongEffectsNow(val status: SongEffectsStatus = SongEffectsStatus.None, val effects: SongEffects? = null)

/** In-process hand-off between [SonoraPlaybackService] and [PlaybackConnectionImpl] (same process), like [QueueStateBus]. */
class SongEffectsBus {
    val now = MutableStateFlow(SongEffectsNow())

    /** False while this phone hosts a Jam that plays every song with the queue's effects. */
    val allowed = MutableStateFlow(true)
}

/**
 * Effects saved for single songs (PLAY-33). A song with saved effects plays with them wherever it is in a queue; the
 * effects of the queue are not touched and come back with the next song.
 *
 * When the user has set effects for the queue, those win, unless `song_effects_override` is on. That is decided when the
 * song starts and holds for its whole turn, so moving a slider through its middle never swaps all effects at once.
 *
 * What the user changes while a song plays with its saved effects is a [draft]: heard at once, for this turn of the song
 * only, until it is saved. It never reaches the queue's effects, where it would first be heard on some later song.
 *
 * A Jam guest plays without its own saved effects: speed and pitch are the host's.
 */
class SongEffectsController(
    saved: Flow<Map<Long, SongEffects>>,
    settings: Flow<AppSettings>,
    private val bus: SongEffectsBus,
    scope: CoroutineScope,
    private val mirroring: () -> Boolean,
    /** Plays with these effects instead of the queue's; null = the queue's. */
    private val apply: (SongEffects?) -> Unit,
) {
    private var saved: Map<Long, SongEffects> = emptyMap()
    private var entry: QueueEntry? = null
    private var draft: SongEffects? = null

    /** Null until the settings are read. */
    private var queueEffects: SongEffects? = null
    private var override = false

    /** Whether the queue's effects win for this turn of the song; null = not decided yet. */
    private var queueWins: Boolean? = null

    init {
        scope.launch {
            settings.collect {
                queueEffects = SongEffects.of(it)
                if (override != it.songEffectsOverride) queueWins = null
                override = it.songEffectsOverride
                refresh()
            }
        }
        scope.launch { saved.collect { this@SongEffectsController.saved = it; refresh() } }
        scope.launch { bus.allowed.collect { refresh() } }
    }

    /** What the current song plays with instead of the queue's effects, if anything. */
    val active: SongEffects? get() = bus.now.value.effects

    /** Call it before the audio of [current] arrives. */
    fun onCurrentChanged(current: QueueEntry?) {
        if (current?.uid != entry?.uid) {
            draft = null
            queueWins = null
        }
        entry = current
        refresh()
    }

    /** Changes what the current song plays with; false when it plays with the queue's effects, so those are meant. */
    fun edit(change: (SongEffects) -> SongEffects): Boolean {
        draft = change(active ?: return false)
        refresh()
        return true
    }

    private fun refresh() {
        val now = now()
        if (now.effects == null) draft = null
        bus.now.value = now
        apply(now.effects)
    }

    private fun now(): SongEffectsNow {
        val own = entry?.let { saved[it.songId] }
        if (own == null) {
            queueWins = null // effects saved from now on are weighed against what the queue plays then
            return SongEffectsNow()
        }
        val queue = queueEffects ?: return SongEffectsNow()
        if (mirroring()) return SongEffectsNow()
        if (!bus.allowed.value) return SongEffectsNow(SongEffectsStatus.OffInJam)
        val wins = queueWins ?: (!override && !queue.isNeutral).also { queueWins = it }
        if (wins) return SongEffectsNow(if (queue == own) SongEffectsStatus.SameAsQueue else SongEffectsStatus.QueueWins)
        if (draft == own) draft = null
        return SongEffectsNow(if (draft == null) SongEffectsStatus.Saved else SongEffectsStatus.Changed, draft ?: own)
    }

    /** The service ends: nothing plays any more. */
    fun release() {
        bus.now.value = SongEffectsNow()
    }
}
