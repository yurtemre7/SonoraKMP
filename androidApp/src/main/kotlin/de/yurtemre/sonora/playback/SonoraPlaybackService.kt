package de.yurtemre.sonora.playback

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import androidx.core.content.IntentCompat
import de.yurtemre.sonora.shared.audio.ClickCounter
import de.yurtemre.sonora.shared.audio.HeadsetButtons
import de.yurtemre.sonora.shared.audio.HeadsetOutcome
import android.util.Log
import android.widget.Toast
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import de.yurtemre.sonora.ui.format.withAppLocale
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionCommands
import de.yurtemre.sonora.jam.JamController
import de.yurtemre.sonora.jam.JamFetchedSongs
import de.yurtemre.sonora.jam.JamGuestActions
import de.yurtemre.sonora.jam.JamPlaybackGuard
import de.yurtemre.sonora.jam.JamUiState
import androidx.media3.session.SessionResult
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import de.yurtemre.sonora.MainActivity
import de.yurtemre.sonora.R
import de.yurtemre.sonora.platform.MediaVolume
import de.yurtemre.sonora.playback.SessionCommands as C
import de.yurtemre.sonora.playback.api.SleepTimerUiState
import de.yurtemre.sonora.playback.sleep.SleepTimer
import de.yurtemre.sonora.playback.sleep.SleepTimerHost
import de.yurtemre.sonora.playback.sleep.SleepTimerNotifier
import de.yurtemre.sonora.shared.library.Placeholders
import de.yurtemre.sonora.shared.library.TitleFormatter
import de.yurtemre.sonora.shared.audio.EqGains
import de.yurtemre.sonora.shared.audio.SpeedPresets
import de.yurtemre.sonora.shared.library.cue.CuePoints
import de.yurtemre.sonora.shared.library.cue.CueRange
import de.yurtemre.sonora.shared.model.AppSettings
import de.yurtemre.sonora.shared.model.EqPreset
import de.yurtemre.sonora.shared.model.MfxPreset
import de.yurtemre.sonora.shared.model.QueueEntry
import de.yurtemre.sonora.shared.model.QueueState
import de.yurtemre.sonora.shared.model.RepeatMode
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.model.SongEffects
import de.yurtemre.sonora.shared.queue.add
import de.yurtemre.sonora.shared.queue.clearUpcoming
import de.yurtemre.sonora.shared.queue.cleared
import de.yurtemre.sonora.shared.queue.currentEntry
import de.yurtemre.sonora.shared.queue.cycleRepeat
import de.yurtemre.sonora.shared.queue.insertAt
import de.yurtemre.sonora.shared.queue.isLast
import de.yurtemre.sonora.shared.queue.load
import de.yurtemre.sonora.shared.queue.moveBehind
import de.yurtemre.sonora.shared.queue.playNext
import de.yurtemre.sonora.shared.queue.quickShuffle
import de.yurtemre.sonora.shared.queue.removeByUid
import de.yurtemre.sonora.shared.queue.restored
import de.yurtemre.sonora.shared.queue.SmartShuffle
import de.yurtemre.sonora.shared.queue.skipTo
import de.yurtemre.sonora.shared.queue.toggleShuffle
import de.yurtemre.sonora.shared.repo.api.CueRepository
import de.yurtemre.sonora.shared.repo.api.LibraryRepository
import de.yurtemre.sonora.shared.repo.api.PodcastRepository
import de.yurtemre.sonora.shared.repo.api.SongStats
import de.yurtemre.sonora.shared.repo.api.SongEffectsRepository
import de.yurtemre.sonora.shared.repo.api.StatsRepository
import de.yurtemre.sonora.shared.audio.output.OutputProfileRepository
import de.yurtemre.sonora.shared.settings.PlaybackStateStore
import de.yurtemre.sonora.shared.settings.RememberedPositionStore
import de.yurtemre.sonora.shared.stats.PlayEventRetention
import de.yurtemre.sonora.shared.settings.SavedPlaybackState
import de.yurtemre.sonora.shared.settings.SettingsRepository
import de.yurtemre.sonora.widget.JumpBackWidget
import de.yurtemre.sonora.widget.QuickStart
import de.yurtemre.sonora.widget.QuickStartSongs
import de.yurtemre.sonora.widget.WidgetActions
import de.yurtemre.sonora.widget.WidgetStateStore
import de.yurtemre.sonora.widget.WidgetUpdater
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.datetime.TimeZone
import kotlinx.coroutines.withContext
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

/** Media3 playback service (PLAY-01, 20–24, 28; WID-*). No Android Auto browsing (D-52). */
@OptIn(UnstableApi::class)
class SonoraPlaybackService : MediaLibraryService(), KoinComponent {
    private val settingsRepo: SettingsRepository by inject()
    private val library: LibraryRepository by inject()
    private val favoritesRepo: de.yurtemre.sonora.shared.repo.api.FavoritesRepository by inject()
    private val stats: StatsRepository by inject()
    private val cueRepo: CueRepository by inject()
    private val stateStore: PlaybackStateStore by inject()
    private val outputRepo: OutputProfileRepository by inject()
    private val positionStore: RememberedPositionStore by inject()
    private val podcasts: PodcastRepository by inject()
    private val queueBus: QueueStateBus by inject()
    private val decoderBus: DecoderInfoBus by inject()
    private val jamFetched: JamFetchedSongs by inject()
    private val songEffectsRepo: SongEffectsRepository by inject()
    private val songEffectsBus: SongEffectsBus by inject()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var exo: ExoPlayer
    private lateinit var player: SonoraForwardingPlayer
    private lateinit var queue: QueueController
    private lateinit var effects: AudioEffects
    private lateinit var songEffects: SongEffectsController
    private lateinit var crossfeed: CrossfeedController
    private lateinit var outputs: OutputProfileController
    private lateinit var fader: TransitionFader
    private lateinit var crossfade: CrossfadeController
    private lateinit var focus: AudioFocusController
    private lateinit var noisy: NoisyAndReconnectHandler
    private lateinit var recorder: ListenStatsRecorder
    private lateinit var persistence: PlaybackPersistence
    private lateinit var positionMemory: PositionMemory
    private lateinit var widget: WidgetUpdater
    private lateinit var sleepTimer: SleepTimer
    private lateinit var abLoop: AbLoopController
    private var session: MediaLibrarySession? = null
    private var settings = AppSettings()
    private var favoriteIds: Set<Long> = emptySet()
    private var timerActive = false
    private var songIndexState: StateFlow<Map<Long, Song>?> = MutableStateFlow(null)
    private var statsState: StateFlow<Map<Long, SongStats>?> = MutableStateFlow(null)
    private var restoreJob: Job? = null
    /** A user load happened; a pending restore must not override it. */
    private var userLoaded = false
    /** Items that failed in a row without anything playing in between (error skip, see [handlePlayerError]). */
    private var consecutiveErrors = 0
    private var lastError: C.PlaybackErrorEvent? = null
    /** Jam guest mode: a mirrored queue is loaded (see [setMirror]); never persisted. */
    private lateinit var mirrorMode: JamMirrorMode
    private val mirroring: Boolean get() = mirrorMode.active
    /** Pauses made for the audio route (unplugged, focus lost); published so a Jam guest stays paused. */
    private var systemPauses = 0L

    // Headset button mapping (ROADMAP 34). Only active when a double or triple press is remapped; see [handleHeadsetButton].
    private val headsetClicks = ClickCounter()
    private val headsetHandler = Handler(Looper.getMainLooper())
    private val headsetFlush = Runnable { headsetClicks.poll(SystemClock.uptimeMillis())?.let(::runHeadsetClicks) }

    private val host = object : SleepTimerHost {
        override val isPlaying: Boolean get() = exo.isPlaying
        override val currentSongId: Long? get() = queue.state.value.currentEntry?.songId
        override val currentEntryId: Long? get() = queue.state.value.currentEntry?.uid
        override val positionMs: Long get() = exo.currentPosition
        override val durationMs: Long
            get() = exo.duration.takeIf { it > 0 } ?: currentSongId?.let(queue::cachedSong)?.playbackDurationMs ?: 0L
        override val userVolume: Double get() = 1.0 // SleepTimer drives VolumeComposer.sleepFade, leaving userVolume untouched
        override fun applyVolume(volume: Double) { player.volumes.sleepFade = volume }
        override fun pauseImmediate() {
            player.pauseImmediately()
            player.volumes.sleepFade = 1.0
        }
        override fun finalizeStop() = player.pause { player.volumes.sleepFade = 1.0 }
        override fun updateControls(active: Boolean) = updateButtons(active)
    }

    private val playerListener = object : Player.Listener {
        override fun onPlaybackStateChanged(state: Int) {
            if (state == Player.STATE_ENDED) queue.onEnded()
        }
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (isPlaying) consecutiveErrors = 0
            persistence.onIsPlayingChanged(isPlaying)
        }
        override fun onPlayerError(error: PlaybackException) = handlePlayerError(error)
        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            if (playWhenReady && reason == Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST) noisy.clearDisconnectFlag()
            if (isSystemPause(playWhenReady, reason)) onSystemPause() // Media3's own focus handling
        }
        override fun onPlaybackSuppressionReasonChanged(reason: Int) = publishExtras() // the same, for a moment
    }

    override fun onCreate() {
        super.onCreate()
        MediaVolume.ensureAudible(this) // PLAY-28
        exo = PlayerFactory.create(this, handleAudioFocus = true) // AudioFocusController switches per pause_on_duck
        player = SonoraForwardingPlayer(exo, scope)
        player.transportInterceptor = ::outsideTransport
        // Hot id → song index: a queue load must not re-read the whole song table (cold Room flow) per tap.
        val songIndex = library.allSongs.map { l -> l.associateBy { it.id } }
            .flowOn(Dispatchers.Default)
            .stateIn(scope, SharingStarted.Eagerly, null)
        songIndexState = songIndex
        val podcastRule = podcasts.rule.stateIn(scope, SharingStarted.Eagerly, null)
        // Latest stats snapshot for smart shuffle; handle() is not suspending, so it reads the cached value.
        statsState = stats.snapshot.map { it.songs }.flowOn(Dispatchers.Default).stateIn(scope, SharingStarted.Eagerly, null)
        queue = QueueController(player, scope, songs = { ids ->
            val index = songIndex.filterNotNull().first()
            podcastRule.filterNotNull().first() // known before anything plays, or a podcast would start from the beginning
            // User cue points clip playback (D-82), except in a Jam: guests mirror the host's unclipped timeline.
            val cues = if (JamClipPolicy.jamActive || mirroring) emptyMap<Long, CueRange>() else cueRepo.userCues(ids)
            buildMap {
                ids.forEach { id ->
                    val song = index[id] ?: jamFetched[id] ?: return@forEach
                    // A CUE virtual track (negative id) already is a clip of its file; user cues do not apply to it.
                    if (song.id < 0) { put(id, song); return@forEach }
                    val clip = CuePoints.clipOf(cues[id], song.durationMs)
                    put(id, if (clip == null) song else song.copy(clipStartMs = clip.startMs.takeIf { it > 0 }, clipEndMs = clip.endMs))
                }
            }
        }, displayTitle = { // LIB-14: notification, lock screen and Auto show the filtered title
            TitleFormatter.displayTitle(
                it.title,
                it.artist,
                settings.filterTitleFeatures,
                settings.filterTitleArtist,
                settings.filterTitleVideoTags,
            )
        }, displayArtist = {
            if (Placeholders.isUnknownArtist(it.artist)) applicationContext.withAppLocale().getString(R.string.unknown_artist) else it.artist
        })
        // A changed cue point reaches the queue's song cache; it clips the song the next time it is loaded.
        scope.launch {
            var before: Map<Long, CueRange>? = null
            cueRepo.userCues.collect { now ->
                before?.let { queue.refreshSongs(CuePoints.changedIds(it, now)) }
                before = now
            }
        }
        // LIB-23: edited tags, moved files and new loudness values reach the loaded queue. The short wait lets a scan
        // that gave songs other ids say so first (`renumbered` below), and joins the changes of a longer pass.
        scope.launch {
            songIndex.filterNotNull().collectLatest { index ->
                delay(LIBRARY_SETTLE_MS)
                withContext(NonCancellable) { queue.onLibraryChanged(index) } // half an update would never be completed
            }
        }
        // Hidden songs are skipped, however they got into the queue: Undo of a queue change, a restored backup.
        scope.launch {
            combine(
                songIndex.filterNotNull(), settingsRepo.hiddenSongPaths.distinctUntilChanged(),
                queue.state.map { it.entries }.distinctUntilChanged(),
            ) { index, hidden, entries ->
                if (hidden.isEmpty()) emptyList() else entries.filter { it.songId !in index }
            }.collectLatest(::dropHidden)
        }
        queue.gains = AudioChain.shared.gains
        recorder = ListenStatsRecorder(player, stats, scope, persistScope, songIdOf = { item ->
            item.mediaId.removePrefix(QueueController.ID_PREFIX).toLongOrNull()
                ?.let { uid -> queue.state.value.entries.firstOrNull { it.uid == uid }?.songId }
                ?.takeIf { jamFetched[it] == null } // gone after the Jam: nothing the stats could name later
        })
        // All transport routes (UI, notification, Bluetooth, widget) record skip/restart stats.
        player.navigator = object : QueueNavigator {
            // A Jam guest follows the host: local skips (notification, Bluetooth, widget) would diverge, so they
            // become requests to the host when it allows guests to skip, and are ignored otherwise. (The app's own
            // UI never gets here while mirroring: JamGuardedPlayback sends its requests directly.)
            override fun skipNext() {
                if (mirroring) return jamGuestRequest { guest, actions -> actions.next(guest) }
                recorder.onSkipNext(queue.state.value.isLast); queue.skipNext()
            }
            override fun skipPrevious(positionMs: Long) {
                if (mirroring) return jamGuestRequest { guest, actions -> actions.previous(guest) }
                recorder.onPrevious(); queue.skipPrevious(positionMs)
            }
        }
        player.modeCommands = object : PlayModeCommands {
            override fun setShuffle(enabled: Boolean) {
                val s = queue.latestState
                if (!mirroring && enabled != s.isShuffled) toggleShuffle(s)
            }
            override fun setRepeat(mode: Int) {
                if (mirroring) return
                setRepeat(
                    when (mode) {
                        Player.REPEAT_MODE_ALL -> RepeatMode.All
                        Player.REPEAT_MODE_ONE -> RepeatMode.One
                        else -> RepeatMode.Off
                    },
                    remember = true,
                )
            }
        }
        persistence = PlaybackPersistence(
            stateStore, scope, snapshot = ::snapshot, positionMs = { exo.currentPosition },
            restoreEnabled = { settingsRepo.settings.first().restoreLastPlayedSong },
            onPeriodic = { positionMemory.rememberCurrent() },
            writeScope = persistScope,
        )
        positionMemory = PositionMemory(
            exo, positionStore, scope,
            songOf = { item ->
                item.mediaId.removePrefix(QueueController.ID_PREFIX).toLongOrNull()
                    ?.let { uid -> queue.state.value.entries.firstOrNull { it.uid == uid }?.songId }
                    ?.let(queue::cachedSong)
            },
            isPodcast = { podcastRule.value?.isPodcast(it) == true },
            active = { !mirroring },
        )
        fader = TransitionFader(exo, player.volumes, scope)
        abLoop = AbLoopController(exo, currentSongId = { queue.state.value.currentEntry?.songId }, onChanged = {
            publishExtras()
            crossfade.onConditionsChanged()
        })
        // Output profiles overlay the global settings; effects and crossfeed follow the overlaid flow.
        outputs = OutputProfileController(
            this, settingsRepo.settings, outputRepo, scope,
            onResolved = { queue.preampDb = it.preampDb; player.volumes.volumeCap = it.volumeCap },
        )
        effects = AudioEffects(exo, outputs.settings, scope).also { it.start() }
        crossfeed = CrossfeedController(this, outputs.settings, scope).also { it.start() }
        mirrorMode = JamMirrorMode(persistence, applyRate = { speed, pitch -> effects.mirrorRate = if (speed == null || pitch == null) null else speed to pitch }, setSkipSilence = { exo.skipSilenceEnabled = it })
        songEffects = SongEffectsController(
            songEffectsRepo.effects, settingsRepo.settings, songEffectsBus, scope,
            mirroring = { mirroring }, apply = { effects.songEffects = it },
        )
        focus = AudioFocusController(
            this, exo, settingsRepo.settings, scope,
            pause = { player.pauseImmediately() },
            resume = { player.play() },
            canResume = { !mirroring },
            onPermanentLoss = ::onSystemPause,
            onPausedByFocusChanged = ::publishExtras,
        ).also { it.start() }
        noisy = NoisyAndReconnectHandler(
            this, exo, settingsRepo.settings, scope,
            pause = { player.pauseImmediately() },
            resume = { player.play() },
            canResume = { !mirroring },
            onPausedByDisconnect = ::onSystemPause,
        ).also { it.start() }
        widget = WidgetUpdater(this, player)
        widget.markStopped() // nothing plays yet, whatever a killed process left behind (WID-04)
        sleepTimer = SleepTimer(scope, host, SleepTimerNotifier(this, ComponentName(this, SonoraPlaybackService::class.java)))
        // EXPERIMENTAL overlap (D-86): idle unless the setting is on; see CrossfadeController.
        crossfade = CrossfadeController(
            this, exo, player.volumes, fader, scope,
            songOf = { item ->
                item.mediaId.removePrefix(QueueController.ID_PREFIX).toLongOrNull()
                    ?.let { uid -> queue.state.value.entries.firstOrNull { it.uid == uid }?.songId }
                    ?.let(queue::cachedSong)
            },
            gainOf = { item -> queue.gainFor(item).linear },
            conditions = {
                CrossfadeConditions(
                    inJam = JamClipPolicy.jamActive || mirroring,
                    sectionRepeats = abLoop.state?.isActive == true,
                    sleepTimerRemainingMs = when (val s = sleepTimer.uiState.value) {
                        is SleepTimerUiState.Countdown -> s.remainingMs
                        is SleepTimerUiState.FinishSong -> 0L
                        is SleepTimerUiState.Tracks -> if (s.remaining <= 1) 0L else null
                        SleepTimerUiState.Inactive -> null
                    },
                )
            },
            onEarlyTransition = { recorder.expectEarlyCompletion(it) },
        )

        exo.addListener(playerListener)
        exo.addAnalyticsListener(object : AnalyticsListener {
            override fun onAudioDecoderInitialized(
                eventTime: AnalyticsListener.EventTime, decoderName: String, initializedTimestampMs: Long, initializationDurationMs: Long,
            ) {
                val timeline = eventTime.timeline
                if (timeline.isEmpty || eventTime.windowIndex >= timeline.windowCount) return
                val mediaId = timeline.getWindow(eventTime.windowIndex, Timeline.Window()).mediaItem.mediaId
                val songId = mediaId.removePrefix(QueueController.ID_PREFIX).toLongOrNull()
                    ?.let { uid -> queue.state.value.entries.firstOrNull { it.uid == uid }?.songId } ?: return
                decoderBus.state.value = DecoderInfo.of(songId, decoderName)
            }
        })
        player.addListener(widget)
        queue.onCurrentChanged = {
            songEffects.onCurrentChanged(it.currentEntry)
            effects.reapplySpeed()
            persistence.onTrackChanged()
        }
        // A scan gave songs other ids: the loaded queue and the track being counted stay the same songs (D-136).
        scope.launch {
            library.renumbered.collect { changes ->
                recorder.onSongIdsChanged(changes)
                queue.onSongIdsChanged(changes)
                songEffects.onCurrentChanged(queue.state.value.currentEntry)
                persistence.onTrackChanged()
            }
        }

        session = MediaLibrarySession.Builder(this, player, callback)
            .setSessionActivity(
                PendingIntent.getActivity(
                    this, 0,
                    Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                ),
            )
            .build()
        setMediaNotificationProvider(
            DefaultMediaNotificationProvider.Builder(this.withAppLocale())
                .setChannelId(CHANNEL_ID)
                .setChannelName(R.string.playback_channel_name)
                .build()
                .apply { setSmallIcon(R.drawable.ic_launcher_monochrome) },
        )
        updateButtons(false)
        recorder.start()
        scope.launch {
            favoritesRepo.favoriteSongs.collect { ids ->
                favoriteIds = ids.keys
                updateButtons(timerActive)
            }
        }
        scope.launch {
            queue.state.collect { updateButtons(timerActive) }
        }

        scope.launch {
            settingsRepo.settings.first().let {
                // Bounded delete of play history past the retention window (once per start).
                PlayEventRetention.cutoffMs(System.currentTimeMillis(), it.playEventRetentionMonths, TimeZone.currentSystemDefault())
                    ?.let { cutoff -> runCatching { stats.prunePlayEvents(cutoff) } }
                player.volumes.userVolume = it.volume
                queue.restoreRepeat(it.repeatMode)
            }
            settingsRepo.settings.collect {
                val prevNotif = settings.notificationAction
                settings = it
                if (prevNotif != it.notificationAction) updateButtons(timerActive)
                queue.replayGainMode = it.replayGainMode
                // queue.preampDb is driven by the output profile controller (global preamp unless a profile overrides it).
                mirrorMode.userSkipSilence = it.skipSilence // stays off while a Jam mirror is loaded
                fader.setFadeSeconds(it.fadeBetweenSongsSeconds)
                crossfade.configure(it.overlapCrossfade, it.fadeBetweenSongsSeconds)
            }
        }
        scope.launch { queue.state.collect { queueBus.state.value = it } }
        scope.launch { JumpBackWidget.follow(this@SonoraPlaybackService, library, stats) }
        scope.launch { sleepTimer.uiState.collect { publishExtras() } }
        scope.launch { queue.state.map { it.currentEntry?.uid }.distinctUntilChanged().collect { sleepTimer.onEntryChanged() } }
        scope.launch { effects.eqInfo.collect { publishExtras() } }
        scope.launch { effects.isEqualizerSupported.collect { publishExtras() } }
        scope.launch { effects.isParametricEqActive.collect { publishExtras() } }
        outputs.start()
        restoreJob = scope.launch { restore() }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? = session

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action
        when (action) {
            SleepTimerNotifier.ACTION_EXTEND -> extendTimer(SLEEP_EXTEND_SEC)
            SleepTimerNotifier.ACTION_END -> sleepTimer.stop()
            in WidgetActions.ALL -> {
                enterForeground()
                session?.let(::addSession) // Media3 takes over the notification: nothing else binds on a cold start
                scope.launch {
                    restoreJob?.join()
                    if (queue.state.value.entries.isEmpty()) return@launch stopWithNothingToPlay(startId)
                    when (action) {
                        WidgetActions.ACTION_PLAY_PAUSE -> when {
                            mirroring -> jamGuestRequest { guest, actions -> actions.playPause(guest) } // the host decides
                            else -> player.togglePlayPauseFromButton()
                        }
                        WidgetActions.ACTION_NEXT -> player.seekToNext()
                        WidgetActions.ACTION_PREVIOUS -> player.seekToPrevious()
                    }
                    triggerNotificationUpdate() // leaves the foreground again when nothing plays
                }
            }
        }
        QuickStart.from(action)?.let { start ->
            enterForeground()
            session?.let(::addSession)
            scope.launch { quickStart(start, intent, startId) }
        }
        return super.onStartCommand(if (isAllowedStart(intent)) intent else Intent(), flags, startId)
    }

    /**
     * A widget button starts this service with `getForegroundService`: without `startForeground` within a few seconds
     * the system crashes the app. Media3 only does that once something plays, and restoring the queue takes a while,
     * so a plain notification comes first. It has the id and channel of Media3's, which replaces it.
     */
    private fun enterForeground() {
        if (isPlaybackOngoing) return
        val context = withAppLocale()
        NotificationManagerCompat.from(this).createNotificationChannel(
            NotificationChannelCompat.Builder(CHANNEL_ID, NotificationManagerCompat.IMPORTANCE_LOW)
                .setName(context.getString(R.string.playback_channel_name))
                .build(),
        )
        val state = WidgetStateStore.load(this)
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentTitle(state.title ?: getString(R.string.app_name))
            .setContentText(state.artist)
            .setSilent(true)
            .build()
        try {
            ServiceCompat.startForeground(
                this, DefaultMediaNotificationProvider.DEFAULT_NOTIFICATION_ID, notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK,
            )
        } catch (e: IllegalStateException) { // ForegroundServiceStartNotAllowedException (API 31+)
            Log.w(TAG, "Not allowed to enter the foreground", e)
        }
    }

    /** A tap on the Quick start or Jump back in widget. */
    private suspend fun quickStart(start: QuickStart, intent: Intent?, startId: Int) {
        val songs = withContext(Dispatchers.Default) {
            QuickStartSongs(library, favoritesRepo, getKoin().get())
                .of(start, intent?.getStringExtra(QuickStart.EXTRA_ALBUM), intent?.getStringExtra(QuickStart.EXTRA_ALBUM_ARTIST))
        }
        // A Jam guest is asked first, like for the app's own Play buttons; the question waits in the app.
        val started = songs.isNotEmpty() && getKoin().get<JamPlaybackGuard>().request(songs, isAdd = false) {
            playNewQueue(songs.map { it.id }, songs.first().id, playlist = null, shuffle = start.shuffled)
        }
        if (started) return // Media3 keeps the service in the foreground from here
        val message = if (songs.isEmpty()) start.nothing else R.string.widget_start_in_jam
        Toast.makeText(this, withAppLocale().getString(message), Toast.LENGTH_LONG).show()
        restoreJob?.join()
        if (queue.state.value.entries.isEmpty()) stopWithNothingToPlay(startId) else triggerNotificationUpdate()
    }

    /** A widget button with no queue to go on with (restoring is off, or its songs are gone): says so and goes away. */
    private fun stopWithNothingToPlay(startId: Int) {
        widget.clear()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelfResult(startId)
    }

    /** Swipe from recents: never clears the saved session; stops only when "keep playing on close" is off. */
    override fun onTaskRemoved(rootIntent: Intent?) {
        if (settings.keepPlayingOnClose) {
            super.onTaskRemoved(rootIntent)
        } else {
            persistence.saveNow()
            positionMemory.flush()
            pauseAllPlayersAndStopSelf()
        }
    }

    override fun onDestroy() {
        persistence.saveNow()
        positionMemory.flush()
        positionMemory.release()
        widget.markStopped()
        sleepTimer.release()
        abLoop.release()
        recorder.release()
        crossfade.release()
        fader.stop()
        effects.stop()
        songEffects.release()
        crossfeed.stop()
        headsetHandler.removeCallbacks(headsetFlush)
        outputs.stop()
        focus.stop()
        noisy.stop()
        queue.release()
        session?.release()
        session = null
        exo.release()
        scope.cancel()
        super.onDestroy()
    }

    /** Runs [request] with the Jam guest state, if this phone is a guest (resolved lazily: no cycle at start-up). */
    private fun jamGuestRequest(request: (JamUiState.Joined, JamGuestActions) -> Unit) {
        val jam = getKoin().getOrNull<JamController>() ?: return
        val guest = jam.state.value as? JamUiState.Joined ?: return
        request(guest, JamGuestActions(jam))
    }

    /**
     * The player's play()/pause() while a Jam guest mirrors: from an outside controller it is a play or a pause
     * request for the host (idempotent, see [jamExternalTransport]), never a local change the host would undo.
     */
    private fun outsideTransport(play: Boolean): Boolean {
        val controller = session?.controllerForCurrentRequest ?: return false
        return when (jamExternalTransport(play, mirroring, isExternal(controller))) {
            ExternalTransport.Local -> false
            ExternalTransport.HostPlay -> true.also { jamGuestRequest { guest, actions -> actions.play(guest) } }
            ExternalTransport.HostPause -> true.also { jamGuestRequest { guest, actions -> actions.pause(guest) } }
        }
    }

    private fun isExternal(controller: MediaSession.ControllerInfo): Boolean =
        isExternalController(controller.packageName, packageName, session?.isMediaNotificationController(controller) == true)

    /** Outside controllers lose seek and queue commands while mirroring ([externalPlayerCommands]); back after. */
    private fun refreshExternalCommands() {
        val s = session ?: return
        s.connectedControllers.filter(::isExternal).forEach { c ->
            s.setAvailableCommands(c, sessionCommandsFor(c), externalPlayerCommands(controllerPlayerCommands(c.isTrusted), mirroring))
        }
    }

    private fun sessionCommandsFor(controller: MediaSession.ControllerInfo): SessionCommands {
        val cmds = MediaSession.ConnectionResult.DEFAULT_SESSION_AND_LIBRARY_COMMANDS.buildUpon()
        if (controller.isTrusted) C.ALL.forEach { cmds.add(C.command(it)) } // see controllerPlayerCommands for who that is
        return cmds.build()
    }

    // ---- session callback ----

    private val callback = object : MediaLibrarySession.Callback {
        override fun onConnect(session: MediaSession, controller: MediaSession.ControllerInfo): MediaSession.ConnectionResult {
            val commands = controllerPlayerCommands(controller.isTrusted)
            return MediaSession.ConnectionResult.AcceptedResultBuilder(session, controller)
                .setAvailableSessionCommands(sessionCommandsFor(controller))
                .setAvailablePlayerCommands(externalPlayerCommands(commands, mirroring && isExternal(controller)))
                .build()
        }

        /**
         * No controller brings its own songs, trusted or not: the app sends library ids ([C.SET_QUEUE]), and Media3
         * would load any address it is given, from the internet or from storage (D-141).
         */
        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: List<MediaItem>,
        ): ListenableFuture<List<MediaItem>> = Futures.immediateFailedFuture(UnsupportedOperationException("library songs only"))

        override fun onPlayerCommandRequest(session: MediaSession, controller: MediaSession.ControllerInfo, playerCommand: Int): Int =
            when (jamExternalCommand(playerCommand, mirroring, isExternal(controller))) {
                // Play/pause from outside succeeds here and is redirected in the player ([outsideTransport]).
                ExternalCommand.Allow -> super.onPlayerCommandRequest(session, controller, playerCommand)
                ExternalCommand.Reject -> SessionResult.RESULT_ERROR_NOT_SUPPORTED
            }

        override fun onMediaButtonEvent(session: MediaSession, controllerInfo: MediaSession.ControllerInfo, intent: Intent): Boolean =
            handleHeadsetButton(intent) || super.onMediaButtonEvent(session, controllerInfo, intent)

        override fun onCustomCommand(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            customCommand: SessionCommand,
            args: Bundle,
        ): ListenableFuture<SessionResult> {
            handle(customCommand.customAction, args)
            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
        }

        override fun onPlaybackResumption(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            isForPlayback: Boolean,
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
            val result = SettableFuture.create<MediaSession.MediaItemsWithStartPosition>()
            scope.launch {
                try {
                    restoreJob?.join()
                    if (exo.mediaItemCount == 0) restore()
                    val items = List(exo.mediaItemCount) { exo.getMediaItemAt(it) }
                    if (items.isEmpty()) result.setException(UnsupportedOperationException("nothing to resume"))
                    else result.set(MediaSession.MediaItemsWithStartPosition(items, exo.currentMediaItemIndex, exo.currentPosition))
                } catch (t: Throwable) {
                    result.setException(t)
                    if (t is CancellationException) throw t
                }
            }
            return result
        }
    }

    /**
     * Counts headset button presses when the user remapped double or triple press; true when the event was consumed.
     * With both on Default (or while a Jam mirror is loaded) nothing is consumed and Media3 keeps its own handling
     * (single = play/pause, double = next, triple = previous). Long presses are ignored, not counted.
     */
    private fun handleHeadsetButton(intent: Intent): Boolean {
        val s = settings
        if (mirroring || HeadsetButtons.isDefault(s.headsetDoublePress, s.headsetTriplePress)) {
            headsetClicks.reset(); headsetHandler.removeCallbacks(headsetFlush)
            return false
        }
        if (intent.action != Intent.ACTION_MEDIA_BUTTON) return false
        val event = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_KEY_EVENT, KeyEvent::class.java) ?: return false
        if (event.keyCode != KeyEvent.KEYCODE_HEADSETHOOK && event.keyCode != KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) return false
        if (event.action != KeyEvent.ACTION_DOWN) return true // the matching key-up
        if (event.repeatCount > 0 || event.isLongPress) return true // long press: ignored
        headsetHandler.removeCallbacks(headsetFlush)
        val now = SystemClock.uptimeMillis()
        headsetClicks.onClick(now).forEach(::runHeadsetClicks)
        headsetClicks.deadline?.let { headsetHandler.postDelayed(headsetFlush, (it - now).coerceAtLeast(0L)) }
        return true
    }

    private fun runHeadsetClicks(clicks: Int) {
        when (HeadsetButtons.outcome(clicks, settings.headsetDoublePress, settings.headsetTriplePress)) {
            HeadsetOutcome.PlayPause -> if (player.isPlaying) player.pause() else player.play()
            HeadsetOutcome.Next -> player.seekToNext()
            HeadsetOutcome.Previous -> player.seekToPrevious()
            HeadsetOutcome.SeekForward -> {
                val duration = exo.duration.takeIf { it > 0 } ?: Long.MAX_VALUE
                player.seekTo((exo.currentPosition + HeadsetButtons.SEEK_FORWARD_MS).coerceAtMost(duration))
            }
            HeadsetOutcome.SeekBack -> player.seekTo((exo.currentPosition - HeadsetButtons.SEEK_BACK_MS).coerceAtLeast(0L))
            HeadsetOutcome.Ignore -> Unit
        }
    }

    private fun handle(action: String, a: Bundle) {
        val s = queue.latestState // edits build on a still-pending edit, so quick commands do not drop each other
        when (action) {
            C.SET_QUEUE -> {
                val ids = a.getLongArray(C.ARG_IDS)?.toList().orEmpty()
                val playlist = a.getString(C.ARG_PLAYLIST)
                playNewQueue(ids, if (a.containsKey(C.ARG_START_SONG)) a.getLong(C.ARG_START_SONG) else null, playlist, a.getBoolean(C.ARG_SHUFFLE), a.getLong(C.ARG_POSITION))
            }
            C.RESTORE_QUEUE -> C.decodeQueue(a.getString(C.ARG_QUEUE_JSON))?.let {
                userLoaded = true
                queue.setQueue(it, a.getLong(C.ARG_POSITION), playWhenReady = a.getBoolean(C.ARG_PLAY, false))
            }
            C.PLAY_NEXT -> queue.applyEdit(s.playNext(a.getLongArray(C.ARG_IDS)?.toList().orEmpty()))
            C.ADD_TO_QUEUE -> queue.applyEdit(s.add(a.getLongArray(C.ARG_IDS)?.toList().orEmpty()))
            C.REMOVE -> removeFromQueue(setOf(a.getLong(C.ARG_UID)))
            C.MOVE -> queue.applyEdit(s.moveBehind(a.getLong(C.ARG_UID), if (a.containsKey(C.ARG_ABOVE)) a.getLong(C.ARG_ABOVE) else null))
            C.INSERT_AT -> queue.applyEdit(s.insertAt(a.getLong(C.ARG_SONG), a.getInt(C.ARG_TO)))
            C.CLEAR_UPCOMING -> queue.applyEdit(s.clearUpcoming())
            C.SKIP_TO -> {
                val idx = s.entries.indexOfFirst { it.uid == a.getLong(C.ARG_UID) }
                if (idx >= 0) queue.applyEdit(s.skipTo(idx))
            }
            C.SET_SHUFFLE -> if (a.getBoolean(C.ARG_ENABLED) != s.isShuffled) toggleShuffle(s)
            C.TOGGLE_SHUFFLE -> toggleShuffle(s)
            C.CYCLE_REPEAT -> setRepeat(s.cycleRepeat().repeat, remember = true)
            C.SET_REPEAT -> RepeatMode.entries.firstOrNull { it.name == a.getString(C.ARG_NAME) }?.let { setRepeat(it, remember = false) }
            C.SKIP_NEXT -> player.seekToNext()
            C.SKIP_PREVIOUS -> player.seekToPrevious()
            C.SET_VOLUME -> {
                val v = a.getFloat(C.ARG_VALUE).toDouble().coerceIn(0.0, 1.0)
                player.volumes.userVolume = v
                persist { setVolume(v) }
            }
            C.SET_ALARM_SOUND -> focus.setAlarm(a.getBoolean(C.ARG_ENABLED))
            C.SET_SPEED -> changeEffects { it.copy(speed = SpeedPresets.clampSpeed(a.getFloat(C.ARG_VALUE).toDouble())) }
            C.SET_PITCH -> changeEffects { it.copy(pitch = SpeedPresets.clampPitch(a.getFloat(C.ARG_VALUE).toDouble())) }
            C.SET_MFX_PRESET -> changeEffects {
                it.copy(preset = SpeedPresets.normalize(MfxPreset.fromStorage(a.getString(C.ARG_NAME))))
            }
            C.SET_BASS_BOOST -> changeEffects { it.withEq(bass = a.getBoolean(C.ARG_ENABLED)) }
            C.SET_WARMTH -> changeEffects { it.withEq(warmth = a.getBoolean(C.ARG_ENABLED)) }
            C.SET_LOFI -> changeEffects { it.withEq(loFi = a.getBoolean(C.ARG_ENABLED)) }
            C.SET_CUSTOM_EQ -> changeEffects { it.withEq(custom = a.getBoolean(C.ARG_ENABLED)) }
            C.SET_EQ_BAND -> {
                val n = effects.bandCount.value
                val band = a.getInt(C.ARG_BAND)
                if (band in 0 until n) {
                    changeEffects { e ->
                        val gains = e.customEqGains.orEmpty().toMutableList()
                        while (gains.size < n) gains.add(0.0)
                        gains[band] = a.getFloat(C.ARG_VALUE).toDouble()
                        // moving a band switches custom EQ on (player_mfx.dart:172)
                        e.copy(customEqGains = gains).withEq(custom = true)
                    }
                }
            }
            C.APPLY_EQ_PRESET -> effects.eqInfo.value?.let { eq ->
                val preset = EqPreset.fromStorage(a.getString(C.ARG_NAME))
                val gains = EqGains.presetGains(preset, eq.centersHz.size, eq.minMb / 100.0, eq.maxMb / 100.0)
                changeEffects { it.copy(customEqGains = gains).withEq(custom = true) }
            }
            C.RESET_EFFECTS -> changeEffects { SongEffects() }
            C.SAVE_SONG_EFFECTS -> saveSongEffects(a.getLong(C.ARG_SONG))
            C.RESET_SONG_EFFECTS -> scope.launch { songEffectsRepo.reset(a.getLong(C.ARG_SONG)) }
            C.SLEEP_START -> sleepTimer.start(a.getLong(C.ARG_SECONDS), a.getBoolean(C.ARG_FINISH_SONG), a.getInt(C.ARG_FADE))
            C.SLEEP_START_TRACKS -> sleepTimer.startTracks(a.getInt(C.ARG_COUNT, 1), a.getInt(C.ARG_FADE))
            C.SLEEP_EXTEND -> extendTimer(a.getLong(C.ARG_SECONDS, SLEEP_EXTEND_SEC))
            C.SLEEP_STOP -> sleepTimer.stop()
            C.CLOSE_PLAYER -> closePlayer()
            C.TOGGLE_FAVORITE -> {
                val song = queue.state.value.currentEntry?.songId?.let(queue::cachedSong)
                if (song != null) scope.launch { favoritesRepo.toggleSong(song.id, song.filePath) }
            }
            C.SET_MIRROR -> setMirror(
                a.getLongArray(C.ARG_IDS)?.toList().orEmpty(), a.getInt(C.ARG_INDEX), a.getLong(C.ARG_POSITION),
                a.getBoolean(C.ARG_PLAY), a.getBoolean(C.ARG_REPEAT_ONE),
            )
            C.SET_MIRROR_RATE -> mirrorMode.setRate(a.getFloat(C.ARG_VALUE, 1f), a.getFloat(C.ARG_PITCH, 1f))
            C.END_MIRROR -> endMirror(C.decodeQueue(a.getString(C.ARG_QUEUE_JSON)), a.getLong(C.ARG_POSITION))
            C.AB_LOOP_SET_A -> if (!mirroring) abLoop.setPointA(if (a.containsKey(C.ARG_POSITION)) a.getLong(C.ARG_POSITION) else null)
            C.AB_LOOP_SET_B -> if (!mirroring) abLoop.setPointB(if (a.containsKey(C.ARG_POSITION)) a.getLong(C.ARG_POSITION) else null)
            C.AB_LOOP_SET_RANGE -> if (!mirroring) abLoop.setRange(a.getLong(C.ARG_START_MS), a.getLong(C.ARG_END_MS))
            C.AB_LOOP_CLEAR -> abLoop.clear()
        }
    }

    /**
     * Smart shuffle ordering for upcoming entries, or null (plain shuffle) when the setting is off. Before the song
     * index has loaded (cold start) it is a plain shuffle too ([SmartShuffle.reorderEntries]).
     * [afterSongId] is the current song the shuffled entries follow, when it stays.
     */
    private fun smartReorder(afterSongId: Long? = null): ((List<QueueEntry>) -> List<QueueEntry>)? {
        if (!settings.smartShuffle) return null
        return { entries ->
            SmartShuffle.reorderEntries(
                entries, songIndexState.value, statsState.value.orEmpty(), System.currentTimeMillis(), afterSongId = afterSongId,
            )
        }
    }

    private fun toggleShuffle(s: QueueState) {
        val ns = s.toggleShuffle(reorder = smartReorder(s.currentEntry?.songId))
        if (ns.isShuffled) recorder.onShuffleSessionStarted()
        queue.applyEdit(ns)
    }

    /**
     * Without the entries [uids]. If the current song goes, the next one plays; if none follows (and the queue does not
     * repeat), playback stops there, like at the end of the queue, instead of going back to the song before.
     */
    private fun removeFromQueue(uids: Set<Long>) {
        val s = queue.latestState
        val isEnd = s.currentEntry?.uid in uids && s.repeat != RepeatMode.All &&
            s.entries.drop(s.currentIndex + 1).all { it.uid in uids }
        if (isEnd) player.pauseImmediately()
        queue.applyEdit(uids.fold(s) { state, uid -> state.removeByUid(uid) })
    }

    /** Removes those of [unknown] (entries the library does not list) that are hidden; a missing file keeps its place. */
    private suspend fun dropHidden(unknown: List<QueueEntry>) {
        if (unknown.isEmpty() || mirroring) return // a Jam guest's queue is the host's
        val paths = unknown.mapNotNull { e -> library.getSong(e.songId)?.let { e.uid to it.filePath } }
        val hidden = settingsRepo.hiddenSongPaths.first() // read last: the song may just have been unhidden
        val uids = paths.filter { it.second in hidden }.mapTo(LinkedHashSet()) { it.first }
        if (uids.isNotEmpty() && !mirroring) removeFromQueue(uids)
    }

    /** [remember]: the user's choice, for the next start too. */
    private fun setRepeat(mode: RepeatMode, remember: Boolean) {
        queue.applyEdit(queue.latestState.copy(repeat = mode))
        if (remember) persist { setRepeatMode(mode) }
    }

    /** The effects of the current song when it plays with its own (PLAY-33), else those of the queue. */
    private fun changeEffects(change: (SongEffects) -> SongEffects) {
        if (!songEffects.edit(change)) persist { updateEffects(change) }
    }

    /** Keeps what [songId] plays with now for good; nothing when the player has moved on to another song. */
    private fun saveSongEffects(songId: Long) {
        val song = queue.state.value.currentEntry?.songId?.takeIf { it == songId }?.let(queue::cachedSong) ?: return
        if (mirroring) return
        val own = songEffects.active
        scope.launch {
            // The settings are read through the same queue as changes to them, so one made just before is in.
            songEffectsRepo.save(song.id, song.filePath, own ?: settingsRepo.updateEffects { it })
        }
    }

    private fun persist(block: suspend SettingsRepository.() -> Unit) {
        scope.launch { settingsRepo.block() }
    }

    private fun extendTimer(sec: Long) =
        sleepTimer.extend(sec, settings.sleepTimerFinishSong, settings.sleepTimerFadeOutSeconds)

    private fun playNewQueue(ids: List<Long>, startSong: Long?, playlist: String?, shuffle: Boolean, positionMs: Long = 0) {
        userLoaded = true
        val s = queue.latestState
        val next = if (shuffle) {
            recorder.onShuffleSessionStarted()
            s.quickShuffle(ids, playlistContext = playlist, reorder = smartReorder())
        } else {
            s.load(ids, startSong, playlist)
        }
        queue.setQueue(next, positionMs)
    }

    /**
     * PLAY-21: clear queue + saved session + widget; Media3 drops the foreground notification once idle/empty.
     * During a Jam mirror the saved session is the guest's own queue: it is kept (it comes back on the next start),
     * the mirror mode ends here, and the Jam controller sees the emptied queue and leaves the Jam.
     */
    private fun closePlayer() {
        sleepTimer.stop()
        abLoop.clear()
        val stop = {
            player.pauseImmediately()
            queue.setQueue(queue.state.value.cleared(), 0, playWhenReady = false)
            exo.stop()
        }
        if (mirroring) {
            mirrorMode.end(stop) // stops while still in mirror mode: the pause's save cannot store the Jam queue
            refreshExternalCommands()
        } else {
            stop()
            persistence.clear()
        }
        widget.clear()
    }

    /**
     * Jam guest mirror: the first call saves the guest's own session once, then persistence pauses (an app killed
     * mid-Jam restores the guest's own queue). Repeat off (one with [repeatOne]), normal speed, skip silence off. When [ids] keeps the
     * playing entry current it stays loaded (no gap) and [play] is honoured; otherwise the mirror loads at
     * [positionMs], paused unless [play].
     */
    private fun setMirror(ids: List<Long>, index: Int, positionMs: Long, play: Boolean, repeatOne: Boolean) {
        val starting = !mirroring
        if (starting) {
            userLoaded = true
            sleepTimer.stop()
            abLoop.clear()
        }
        val edit = mirrorEdit(queue.state.value, queue.latestState, mirroring, ids, index, positionMs, play, repeatOne)
        mirrorMode.begin {
            when (edit) {
                is MirrorEdit.Keep -> {
                    queue.applyEdit(edit.state)
                    if (edit.play && !exo.playWhenReady) player.play()
                }
                is MirrorEdit.Load -> {
                    if (!edit.play) player.pauseImmediately() // a paused start: never let the old item play on meanwhile
                    queue.setQueue(edit.state, edit.positionMs, playWhenReady = edit.play)
                }
            }
        }
        if (starting) refreshExternalCommands()
    }

    /** Ends the Jam mirror: [restored] (the guest's own queue) comes back paused at [positionMs]. */
    private fun endMirror(restored: QueueState?, positionMs: Long) {
        if (!mirroring) return
        mirrorMode.end { player.pauseImmediately() } // pause first: still in mirror mode, still at Jam speed
        refreshExternalCommands()
        if (restored != null) {
            queue.setQueue(restored, positionMs, playWhenReady = false)
        } else {
            queue.setQueue(queue.state.value.cleared(), 0, playWhenReady = false)
            persistence.clear()
        }
    }

    private fun updateButtons(active: Boolean) {
        timerActive = active
        val q = queue.state.value
        val curId = q.currentEntry?.songId
        session?.setMediaButtonPreferences(
            NotificationButtons.build(
                this,
                active,
                action = settings.notificationAction,
                isFavorite = curId != null && curId in favoriteIds,
                repeat = q.repeat,
                isShuffled = q.isShuffled,
            ),
        )
    }

    /** The player paused for the audio route: tell controllers (a Jam guest must not be restarted by the host). */
    private fun onSystemPause() {
        systemPauses++
        publishExtras()
    }

    /** Another app has the audio for a moment, in either of the two focus modes ([AudioFocusController]). */
    private fun isInterrupted(): Boolean =
        exo.playbackSuppressionReason == Player.PLAYBACK_SUPPRESSION_REASON_TRANSIENT_AUDIO_FOCUS_LOSS || focus.pausedByFocus

    private fun publishExtras() {
        val s = session ?: return
        s.setSessionExtras(
            C.toBundle(
                C.Extras(
                    sleepTimer.uiState.value, effects.isEqualizerSupported.value, effects.eqInfo.value,
                    lastError, systemPauses, effects.isParametricEqActive.value, abLoop.state, isInterrupted(),
                ),
            ),
        )
    }

    // ---- errors ----

    /**
     * An unplayable item (I/O, missing file, unparsable or undecodable media) is skipped instead of stopping
     * playback (departs from Flutter). Playback stops only once every item in the loaded window failed in a row.
     */
    private fun handlePlayerError(error: PlaybackException) {
        val songId = queue.state.value.currentEntry?.songId
        val skippable = error.errorCode in 2000..4999 // IO_*, PARSING_*, DECODING_* / DECODER_*
        consecutiveErrors++
        val q = queue.state.value
        // Last logical item: only repeat-all wraps; otherwise this ends like a normal queue end (queue kept).
        val atEnd = q.currentIndex >= q.entries.size - 1 && q.repeat != RepeatMode.All
        val stop = !skippable || atEnd || consecutiveErrors >= exo.mediaItemCount.coerceAtLeast(1)
        Log.w(TAG, "Playback error ${error.errorCodeName} on song $songId (${consecutiveErrors} in a row, " +
            if (stop) "stopping)" else "skipping)", error)
        de.yurtemre.sonora.diagnostics.DiagnosticsLog.error(
            "Playback",
            "Playback error ${error.errorCodeName} on song $songId (${consecutiveErrors} in a row, ${if (stop) "stopping" else "skipping"})",
            error,
        )
        lastError = C.PlaybackErrorEvent((lastError?.id ?: 0L) + 1, songId, error.errorCode, stop, inARow = consecutiveErrors)
        publishExtras()
        if (stop) {
            consecutiveErrors = 0
            player.pauseImmediately()
            return
        }
        // Next in the window; past the window edge the queue reloads around the next logical item (repeat-all wraps).
        val next = exo.currentMediaItemIndex + 1
        if (next < exo.mediaItemCount) {
            exo.seekTo(next, 0)
            exo.prepare()
            exo.playWhenReady = true
        } else if (q.repeat == RepeatMode.All && exo.mediaItemCount == q.entries.size) {
            exo.seekTo(0, 0)
            exo.prepare()
            exo.playWhenReady = true
        } else {
            queue.skipNext()
        }
    }

    // ---- persistence ----

    private fun snapshot(): SavedPlaybackState? {
        val s = queue.state.value
        val cur = s.currentEntry ?: return null
        return SavedPlaybackState(
            songId = cur.songId,
            queueIds = s.entries.map { it.songId },
            originalQueueIds = s.original.map { it.songId },
            positionMs = exo.currentPosition,
            isShuffled = s.isShuffled,
            currentIndex = s.currentIndex,
            playlistContext = s.playlistContext,
        )
    }

    /** PLAY-24: restore the last session paused at its position (only into an empty queue). */
    private suspend fun restore() {
        if (queue.state.value.entries.isNotEmpty() || userLoaded) return
        recorder.pauseRecording()
        try {
            val saved = persistence.loadForRestore() ?: return
            val known = library.allSongs.first().mapTo(HashSet()) { it.id }
            if (saved.songId !in known || userLoaded) return
            val state = QueueState(repeat = settingsRepo.settings.first().repeatMode).restored(saved, known)
            queue.setQueue(state, saved.positionMs, playWhenReady = false).join()
        } finally {
            recorder.resumeRecording()
        }
    }

    companion object {
        const val CHANNEL_ID = "playback"
        const val SLEEP_EXTEND_SEC = 60L
        private const val LIBRARY_SETTLE_MS = 500L
        private const val TAG = "SonoraPlayback"
        /** Single-threaded process-lifetime I/O scope so final writes outlive service teardown and stay FIFO-ordered. */
        private val persistScope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))
    }
}
