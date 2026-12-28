package de.yurtemre.sonora.alarm

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import de.yurtemre.sonora.jam.JamController
import de.yurtemre.sonora.playback.RAW_PLAYBACK
import de.yurtemre.sonora.playback.api.PlaybackConnection
import de.yurtemre.sonora.shared.alarm.Alarm
import de.yurtemre.sonora.shared.alarm.AlarmFade
import de.yurtemre.sonora.shared.alarm.AlarmSchedule
import de.yurtemre.sonora.shared.alarm.AlarmSource
import de.yurtemre.sonora.shared.alarm.AlarmSourceResolver
import de.yurtemre.sonora.shared.alarm.ResolvedAlarmSource
import de.yurtemre.sonora.shared.model.RepeatMode
import de.yurtemre.sonora.shared.repo.api.LibraryRepository
import de.yurtemre.sonora.shared.repo.api.PlaylistRepository
import de.yurtemre.sonora.shared.settings.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

/** The alarm that is ringing right now, for [AlarmRingActivity]. */
data class RingingAlarm(val alarmId: String, val hour: Int, val minute: Int, val label: String, val snoozeMinutes: Int)

object AlarmRingState {
    val ringing = MutableStateFlow<RingingAlarm?>(null)
}

/**
 * Rings a due alarm. A foreground service (media playback) keeps the process alive and shows the alarm notification
 * with Snooze and Dismiss. The music goes through the existing playback service with a fade-in volume ramp; when the
 * source is missing, the library is empty, nothing plays within [START_TIMEOUT_MS] or the music breaks off later, the
 * system alarm sound rings instead (also with the fade-in). Snooze and Dismiss, or [AlarmSchedule.RING_TIMEOUT_MS], end it.
 */
class AlarmService : Service(), KoinComponent {
    private val store: AlarmStore by inject()
    private val scheduler: AlarmScheduler by inject()
    private val library: LibraryRepository by inject()
    private val playlists: PlaylistRepository by inject()
    private val settings: SettingsRepository by inject()
    // The raw connection: a Jam guest's "choose what to do" gate must never swallow an alarm.
    private val playback: PlaybackConnection by inject(RAW_PLAYBACK)

    private val jam: JamController by inject()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val notifier by lazy { AlarmNotifier(this) }
    private var ringJob: Job? = null
    private var timeoutJob: Job? = null
    private var stopJob: Job? = null
    private var current: Alarm? = null
    private var fallback: MediaPlayer? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var stopping = false

    /** The user's own volume, to put back once the fade-in (or the alarm) is over; null while no ramp is in progress. */
    private var restoreVolume: Double? = null
    /** The repeat mode from before the alarm, whose music goes round; null while the user's own is on. */
    private var restoreRepeat: RepeatMode? = null
    private var musicIssued = false
    /** The player plays as an alarm (phone's alarm volume) and must be set back to music. */
    private var alarmSound = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_SNOOZE -> stopRinging(snooze = true)
            ACTION_DISMISS -> stopRinging(snooze = false)
            else -> startRinging(intent?.getStringExtra(EXTRA_ALARM_ID))
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        stopFallback()
        if (musicIssued) {
            musicIssued = false
            runCatching { playback.pause() }
        }
        endAlarmSound()
        endAlarmRepeat()
        restoreVolume?.let {
            restoreVolume = null
            runCatching { playback.setUserVolume(it.toFloat()) }
        }
        AlarmRingState.ringing.value = null
        releaseWakeLock()
        super.onDestroy()
    }

    private fun startRinging(id: String?) {
        val alarm = id?.let { store.snapshot().alarm(it) }
        // A foreground start must always show a notification; for a vanished alarm it is gone again at once.
        val shown = alarm ?: Alarm(id.orEmpty(), 0, 0, enabled = false)
        try {
            ServiceCompat.startForeground(this, AlarmNotifier.NOTIFICATION_ID, notifier.build(shown), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        } catch (_: Exception) {
            // Not allowed to run as a foreground service right now: still show the heads-up and ring from this process.
            if (alarm != null) notifier.notifyOnly(alarm)
        }
        if (alarm == null) {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            notifier.cancel()
            releaseWakeLock()
            stopSelf()
            return
        }
        stopping = false
        stopJob?.cancel()
        stopJob = null
        ringJob?.cancel()
        timeoutJob?.cancel()
        stopFallback()
        acquireWakeLock()
        current = alarm
        AlarmRingState.ringing.value = RingingAlarm(alarm.id, alarm.hour, alarm.minute, alarm.label, alarm.snoozeMinutes)
        ringJob = scope.launch { ring(alarm) }
        timeoutJob = scope.launch {
            delay(AlarmSchedule.RING_TIMEOUT_MS)
            stopRinging(snooze = false)
        }
    }

    private suspend fun ring(alarm: Alarm) {
        val resolved = if (alarm.source == AlarmSource.DefaultSound) {
            null
        } else {
            withTimeoutOrNull(LIBRARY_TIMEOUT_MS) {
                AlarmSourceResolver.resolve(alarm.source, library.allSongs.first(), playlists.playlists.first())
            }
        }
        if (resolved != null) {
            jam.leaveForAlarm() // the host's next state would put its own music, or silence, in the alarm's place
            playMusic(alarm, resolved)
        }
        playDefaultSound(alarm)
    }

    /**
     * Plays [resolved] through the playback service with the fade-in and stays with it; returns once it is not heard:
     * it never started, or it broke off.
     */
    private suspend fun playMusic(alarm: Alarm, resolved: ResolvedAlarmSource) {
        val own = restoreVolume ?: settings.settings.first().volume.coerceIn(0.0, 1.0)
        restoreVolume = own
        // A volume turned all the way down must not silence the alarm; the user's own value is restored afterwards.
        val target = own.coerceAtLeast(MIN_ALARM_VOLUME)
        val fade = alarm.fadeInSec
        musicIssued = true
        if (fade > 0) playback.setUserVolume(0f) else if (target != own) playback.setUserVolume(target.toFloat())
        alarmSound = true
        playback.setAlarmSound(true) // before the first note
        withTimeoutOrNull(CONNECT_TIMEOUT_MS) { playback.player.first { it.isConnected } }
        // The queue loops, so a short source keeps ringing until it is dismissed.
        val repeat = playback.player.value.repeat
        if (repeat != RepeatMode.All) {
            restoreRepeat = restoreRepeat ?: repeat
            playback.setRepeatForNow(RepeatMode.All)
        }
        playback.playSong(resolved.songs.first(), resolved.songs, resolved.playlistId)
        if (waitUntilHeard(resolved.songs.mapTo(HashSet()) { it.id })) {
            coroutineScope {
                val fadeIn = launch { ramp(fade, target) { playback.setUserVolume(it.toFloat()) } }
                waitUntilSilent()
                fadeIn.cancel()
            }
        }
        playback.pause()
    }

    /** What the player has reached: it is heard while this changes (its reported "playing" is optimistic). */
    private fun progress() = currentItem()?.entryUid to playback.currentPositionMs()

    /** From the queue: the player's current song already shows the one that was asked for. */
    private fun currentItem() = playback.queue.value.let { it.items.getOrNull(it.currentIndex) }

    /** True once one of [songs] really advances; a song that was loaded before, paused or playing, does not count. */
    private suspend fun waitUntilHeard(songs: Set<Long>): Boolean {
        var last = progress()
        return withTimeoutOrNull(START_TIMEOUT_MS) {
            do {
                delay(POLL_MS)
                val before = last
                last = progress()
                val advances = last.first == before.first && last.second > before.second
            } while (!advances || currentItem()?.song?.id !in songs)
            true
        } ?: false
    }

    /**
     * Returns when the music breaks off by itself: nothing left that plays, the headphones it played in are gone, or
     * it hangs. Music that the user paused, or a call, stays paused.
     */
    private suspend fun waitUntilSilent() {
        val systemPauses = playback.player.value.systemPauseId
        var last = progress()
        var silentMs = 0L
        while (silentMs < START_TIMEOUT_MS) {
            delay(POLL_MS)
            val player = playback.player.value
            if (player.hasError || player.systemPauseId != systemPauses) return
            val now = progress()
            silentMs = if (now != last || !player.playWhenReady) 0 else silentMs + POLL_MS
            last = now
        }
    }

    private suspend fun playDefaultSound(alarm: Alarm) {
        val player = systemSounds().firstNotNullOfOrNull { runCatching { createSystemSoundPlayer(it) }.getOrNull() } ?: return
        fallback = player
        runCatching {
            player.setVolume(if (alarm.fadeInSec > 0) 0f else 1f, if (alarm.fadeInSec > 0) 0f else 1f)
            player.start()
        }.onFailure { stopFallback(); return }
        ramp(alarm.fadeInSec, 1.0) { v -> runCatching { player.setVolume(v.toFloat(), v.toFloat()) } }
    }

    /** The phone's alarm sound; it can be a file that is gone, then the next one. */
    private fun systemSounds(): Sequence<Uri> = sequenceOf(
        { RingtoneManager.getActualDefaultRingtoneUri(this, RingtoneManager.TYPE_ALARM) },
        { RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM) },
        { RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE) },
    ).mapNotNull { sound -> runCatching { sound() }.getOrNull() }

    private fun createSystemSoundPlayer(uri: Uri): MediaPlayer {
        val player = MediaPlayer()
        return runCatching { player.prepareAlarm(uri) }.onFailure { player.release() }.getOrThrow()
    }

    private fun MediaPlayer.prepareAlarm(uri: Uri): MediaPlayer =
        apply {
            setWakeMode(this@AlarmService, PowerManager.PARTIAL_WAKE_LOCK)
            setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build(),
            )
            setDataSource(this@AlarmService, uri)
            isLooping = true
            prepare()
        }

    /** Steps the volume from silence up to [target] over [fadeSec]; [apply] sets one step. Ends exactly at [target]. */
    private suspend fun ramp(fadeSec: Int, target: Double, apply: (Double) -> Unit) {
        val steps = AlarmFade.steps(fadeSec)
        val stepMs = AlarmFade.stepMs(fadeSec)
        for (i in 1..steps) {
            delay(stepMs)
            apply(AlarmFade.volumeAt(i, steps, target))
        }
        // No fade: straight to the target.
        if (steps == 0) apply(target)
    }

    private fun stopRinging(snooze: Boolean) {
        if (stopping) return
        val alarm = current
        if (alarm == null && restoreVolume == null) {
            notifier.cancel()
            releaseWakeLock()
            stopSelf() // nothing is ringing (a stale notification button)
            return
        }
        stopping = true
        current = null
        timeoutJob?.cancel()
        ringJob?.cancel()
        AlarmRingState.ringing.value = null
        stopFallback()
        if (alarm != null) {
            if (snooze) store.update { AlarmSchedule.snooze(it, alarm.id, System.currentTimeMillis()) }
            scheduler.reschedule()
        }
        val music = musicIssued
        musicIssued = false
        // Not tied to the jobs cancelled above. The pause fades out and then brings back the volume it started from
        // (mid-ramp), so the user's own volume is put back only after that.
        stopJob = scope.launch {
            if (music) {
                playback.pause()
                delay(PAUSE_FADE_MS)
            }
            endAlarmSound()
            endAlarmRepeat()
            restoreVolume?.let {
                restoreVolume = null
                playback.setUserVolume(it.toFloat())
            }
            ServiceCompat.stopForeground(this@AlarmService, ServiceCompat.STOP_FOREGROUND_REMOVE)
            notifier.cancel()
            releaseWakeLock()
            stopSelf()
        }
    }

    private fun endAlarmSound() {
        if (!alarmSound) return
        alarmSound = false
        runCatching { playback.setAlarmSound(false) }
    }

    private fun endAlarmRepeat() {
        val own = restoreRepeat ?: return
        restoreRepeat = null
        if (playback.player.value.repeat == RepeatMode.All) runCatching { playback.setRepeatForNow(own) } // else changed meanwhile
    }

    private fun acquireWakeLock() {
        val lock = wakeLock ?: getSystemService(PowerManager::class.java)
            ?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, WAKE_LOCK_TAG)
            ?.apply { setReferenceCounted(false) }
            ?.also { wakeLock = it }
            ?: return
        runCatching { lock.acquire(WAKE_LOCK_TIMEOUT_MS) }
    }

    private fun releaseWakeLock() {
        wakeLock?.let { lock ->
            runCatching { if (lock.isHeld) lock.release() }
        }
    }

    private fun stopFallback() {
        fallback?.let { p ->
            runCatching { if (p.isPlaying) p.stop() }
            runCatching { p.release() }
        }
        fallback = null
    }

    companion object {
        const val ACTION_RING = "de.yurtemre.sonora.action.ALARM_RING"
        const val ACTION_SNOOZE = "de.yurtemre.sonora.action.ALARM_SNOOZE"
        const val ACTION_DISMISS = "de.yurtemre.sonora.action.ALARM_DISMISS"
        const val EXTRA_ALARM_ID = "alarm_id"

        private const val WAKE_LOCK_TAG = "SonoraKMP:AlarmService"
        private const val WAKE_LOCK_TIMEOUT_MS = AlarmSchedule.RING_TIMEOUT_MS + 60_000L
        private const val LIBRARY_TIMEOUT_MS = 5_000L
        private const val CONNECT_TIMEOUT_MS = 5_000L
        private const val START_TIMEOUT_MS = 12_000L
        private const val POLL_MS = 250L
        private const val PAUSE_FADE_MS = 700L
        private const val MIN_ALARM_VOLUME = 0.4

        /** Starts ringing alarm [id]; falls back to the notification alone when the system refuses a foreground start. */
        fun ring(context: Context, id: String) {
            val app = context.applicationContext
            val intent = Intent(app, AlarmService::class.java).setAction(ACTION_RING).putExtra(EXTRA_ALARM_ID, id)
            try {
                ContextCompat.startForegroundService(app, intent)
            } catch (_: Exception) {
                // e.g. ForegroundServiceStartNotAllowedException: at least show the alarm.
                runCatching {
                    val data = org.koin.core.context.GlobalContext.get().get<AlarmStore>().snapshot()
                    data.alarm(id)?.let { AlarmNotifier(app).notifyOnly(it) }
                }
            }
        }
    }
}
