package de.yurtemre.sonora.playback

import android.app.Application
import android.content.ContextWrapper
import android.content.Intent
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.os.Bundle
import android.os.Looper
import android.view.KeyEvent
import androidx.media3.common.C as Media3
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.MediaLibraryService.MediaLibrarySession
import androidx.test.core.app.ApplicationProvider
import de.yurtemre.sonora.jam.JamPlaybackGuard
import de.yurtemre.sonora.playback.api.SleepTimerUiState
import de.yurtemre.sonora.playback.api.SongEffectsStatus
import de.yurtemre.sonora.shared.model.SongEffects
import de.yurtemre.sonora.shared.repo.api.SongEffectsRepository
import de.yurtemre.sonora.shared.model.HeadsetAction
import de.yurtemre.sonora.shared.model.QueueState
import de.yurtemre.sonora.shared.model.RepeatMode
import de.yurtemre.sonora.shared.queue.currentEntry
import de.yurtemre.sonora.shared.repo.api.FavoritesRepository
import de.yurtemre.sonora.shared.repo.api.LibraryRepository
import de.yurtemre.sonora.shared.repo.api.StatsRepository
import de.yurtemre.sonora.shared.settings.PlaybackStateStore
import de.yurtemre.sonora.shared.settings.SavedPlaybackState
import de.yurtemre.sonora.shared.settings.SettingsRepository
import de.yurtemre.sonora.testing.ClockedAudioTrack
import de.yurtemre.sonora.testing.FakeLibrary
import de.yurtemre.sonora.testing.startTestKoin
import de.yurtemre.sonora.testing.testSong
import de.yurtemre.sonora.ui.screens.jam.FakeJamControls
import de.yurtemre.sonora.widget.WidgetState
import de.yurtemre.sonora.widget.WidgetStateStore
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.time.Duration
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.loadKoinModules
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import org.koin.java.KoinJavaComponent.get
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ServiceController
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowBinder
import de.yurtemre.sonora.playback.SessionCommands as C

/** The real service with the real player and real (silent) files, driven the way the app drives it: through a controller. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, shadows = [ClockedAudioTrack::class])
class PlaybackServiceTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private lateinit var service: ServiceController<SonoraPlaybackService>
    private lateinit var controller: MediaController
    private val queue: QueueState get() = get<QueueStateBus>(QueueStateBus::class.java).state.value
    private val settings get() = get<SettingsRepository>(SettingsRepository::class.java)
    private val saved get() = runBlocking { get<PlaybackStateStore>(PlaybackStateStore::class.java).load() }
    private val extras get() = C.fromBundle(controller.sessionExtras)

    private val others = mutableListOf<MediaController>()

    @After fun tearDown() {
        others.forEach { it.release() }
        if (::controller.isInitialized) controller.release()
        if (::service.isInitialized) runCatching { service.destroy() }
        stopKoin()
    }

    /** [broken]: songs whose file is missing. [before] runs before the service exists. */
    private fun start(songs: Int = 4, broken: Set<Long> = emptySet(), cueTracks: Int = 0, before: suspend () -> Unit = {}) {
        val list = (1L..songs).map { id ->
            val file = File(app.cacheDir, "$id.wav")
            if (id in broken) file.delete() else writeSilence(file)
            testSong(id, "Song $id").copy(filePath = file.path, durationMs = SONG_MS.toLong())
        }
        // The tracks of a CUE album have negative ids and share one file.
        startTestKoin(app, list + (1L..cueTracks).map { list.first().copy(id = -it, title = "Track $it") })
        loadKoinModules(
            module { single { QueueStateBus() }; single { DecoderInfoBus() }; single { SongEffectsBus() }; single { JamPlaybackGuard(FakeJamControls()) } },
        )
        runBlocking { before() }
        startService()
    }

    private fun startService() {
        service = Robolectric.buildService(SonoraPlaybackService::class.java).create()
        val session = checkNotNull(session())
        service.get().addSession(session) // as when the app binds to it
        val future = MediaController.Builder(app, session.token).buildAsync()
        waitFor("the controller") { future.isDone }
        controller = future.get()
        idle()
    }

    /** The app was closed and is opened again. */
    private fun restart() {
        val last = queue.entries.map { it.songId } to current()
        controller.release()
        service.destroy()
        waitFor("saved") { saved?.let { it.queueIds to it.songId } == last }
        get<QueueStateBus>(QueueStateBus::class.java).state.value = QueueState()
        startService()
    }

    private fun session(): MediaLibrarySession? {
        val field = SonoraPlaybackService::class.java.getDeclaredField("session").apply { isAccessible = true }
        return field.get(service.get()) as MediaLibrarySession?
    }

    /**
     * A WAV of zeros, sparse on disk. Two hours long, so that no song is over in the middle of a test.
     */
    private fun writeSilence(file: File) {
        val rate = 48_000
        val frame = 4 // two channels, 16 bit
        val data = SONG_MS / 1000 * rate * frame
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray()); putInt(36 + data); put("WAVEfmt ".toByteArray())
            putInt(16); putShort(1); putShort(2); putInt(rate); putInt(rate * frame); putShort(frame.toShort()); putShort(16)
            put("data".toByteArray()); putInt(data)
        }.array()
        RandomAccessFile(file, "rw").use { it.setLength(0); it.write(header); it.setLength(44L + data) }
    }

    /** The clock only moves here: fades, delayed saves and the sleep timer all wait on it. */
    private fun idle() = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20))

    private fun waitFor(what: String, condition: () -> Boolean) {
        val end = System.currentTimeMillis() + 10_000
        while (!condition()) {
            if (System.currentTimeMillis() > end) fail("timed out: $what; queue ${ids()} at ${queue.currentIndex}, ${player()}")
            idle()
            Thread.sleep(10)
        }
    }

    private fun player() = if (!::controller.isInitialized) "no controller" else with(controller) {
        "player state $playbackState, playWhenReady $playWhenReady, suppressed $playbackSuppressionReason, " +
            "$currentPosition ms, error $playerError, last ${extras.playbackError}"
    }

    /** Lets everything that is under way finish, to check that something did not happen. */
    private fun settle() = repeat(50) { idle(); Thread.sleep(5) }

    private fun send(action: String, args: Bundle.() -> Unit = {}) {
        controller.sendCustomCommand(C.command(action), Bundle().apply(args))
        idle()
    }

    private fun play(vararg ids: Long, startAt: Long = ids.first(), shuffle: Boolean = false) {
        send(C.SET_QUEUE) { putLongArray(C.ARG_IDS, ids); putLong(C.ARG_START_SONG, startAt); putBoolean(C.ARG_SHUFFLE, shuffle) }
        waitFor("the queue") { ids().toSet() == ids.toSet() && controller.mediaItemCount > 0 }
        waitFor("playing") { controller.isPlaying }
    }

    /** A song that is still loading ignores a seek. */
    private fun seekTo(positionMs: Long) {
        waitFor("the song to load") { controller.isCurrentMediaItemSeekable }
        controller.seekTo(positionMs)
    }

    private fun ids() = queue.entries.map { it.songId }
    private fun current() = queue.currentEntry?.songId
    private fun uid(song: Long) = queue.entries.first { it.songId == song }.uid

    // ---- the queue ----

    @Test fun aNewQueueStartsAtTheTappedSong() {
        start()
        play(1, 2, 3, startAt = 2)
        assertEquals(listOf(1L, 2L, 3L), ids())
        assertEquals(2L, current())
        assertEquals("Song 2", controller.mediaMetadata.title)
    }

    @Test fun aCueAlbumStartsAtTheTappedTrack() {
        start(cueTracks = 3)
        play(-1, -2, -3, startAt = -2)
        assertEquals(-2L, current())
        assertEquals("Track 2", controller.mediaMetadata.title)
    }

    @Test fun queueEditsKeepTheSongPlaying() {
        start()
        play(1, 2)
        send(C.PLAY_NEXT) { putLongArray(C.ARG_IDS, longArrayOf(3)) }
        send(C.ADD_TO_QUEUE) { putLongArray(C.ARG_IDS, longArrayOf(4)) }
        waitFor("both added") { ids() == listOf(1L, 3L, 2L, 4L) }
        send(C.MOVE) { putLong(C.ARG_UID, uid(4)); putLong(C.ARG_ABOVE, uid(1)) }
        waitFor("moved") { ids() == listOf(1L, 4L, 3L, 2L) }
        send(C.REMOVE) { putLong(C.ARG_UID, uid(3)) }
        waitFor("removed") { ids() == listOf(1L, 4L, 2L) }
        waitFor("the player follows") { controller.mediaItemCount == 3 }
        assertEquals(1L, current())
        assertTrue(controller.playWhenReady)
        send(C.CLEAR_UPCOMING)
        waitFor("cleared") { ids() == listOf(1L) }
        assertTrue(controller.playWhenReady)
    }

    /** Two taps in a row, before the first one is through, must both count. */
    @Test fun quickEditsDoNotDropEachOther() {
        start(songs = 6)
        play(1)
        for (id in 2L..6L) controller.sendCustomCommand(C.command(C.ADD_TO_QUEUE), Bundle().apply { putLongArray(C.ARG_IDS, longArrayOf(id)) })
        waitFor("all added") { ids() == listOf(1L, 2L, 3L, 4L, 5L, 6L) }
    }

    @Test fun skippingFollowsTheQueue() {
        start()
        play(1, 2, 3)
        send(C.SKIP_NEXT)
        waitFor("the second song") { current() == 2L && controller.mediaMetadata.title == "Song 2" }
        controller.pause()
        settle() // the fade before the pause
        seekTo(0) // later in a song, Previous goes to its start
        settle()
        send(C.SKIP_PREVIOUS)
        waitFor("the first song") { current() == 1L }
        controller.play()
        send(C.SKIP_TO) { putLong(C.ARG_UID, uid(3)) }
        waitFor("the third song") { current() == 3L }
        waitFor("still playing") { controller.isPlaying }
    }

    @Test fun shuffleKeepsTheSongAndUnshuffleBringsTheOrderBack() {
        start()
        play(1, 2, 3, 4, startAt = 2)
        send(C.SET_SHUFFLE) { putBoolean(C.ARG_ENABLED, true) }
        waitFor("shuffled") { queue.isShuffled }
        assertEquals(2L, current())
        assertEquals(setOf(1L, 2L, 3L, 4L), ids().toSet())
        send(C.TOGGLE_SHUFFLE)
        waitFor("in order") { !queue.isShuffled && ids() == listOf(1L, 2L, 3L, 4L) }
        assertEquals(2L, current())
        assertTrue(controller.playWhenReady)
    }

    @Test fun repeatGoesRoundAndIsRemembered() {
        start()
        play(1, 2)
        val seen = List(3) {
            val before = queue.repeat
            send(C.CYCLE_REPEAT)
            waitFor("the next repeat mode") { queue.repeat != before }
            queue.repeat
        }
        assertEquals(RepeatMode.entries.toSet(), seen.toSet())
        send(C.CYCLE_REPEAT)
        waitFor("stored") { runBlocking { settings.settings.first().repeatMode } == queue.repeat && queue.repeat != RepeatMode.Off }
    }

    /** P-9: a car or a watch sets the modes on the player itself; the app's own queue has to follow. */
    @Test fun shuffleFromACarShufflesTheAppsQueue() {
        start()
        play(1, 2, 3, 4, startAt = 2)
        controller.shuffleModeEnabled = true
        waitFor("shuffled") { queue.isShuffled }
        waitFor("the car sees it") { controller.shuffleModeEnabled }
        assertFalse("ExoPlayer would shuffle a second time", session()!!.player.let { (it as SonoraForwardingPlayer).wrappedPlayer.shuffleModeEnabled })
        controller.shuffleModeEnabled = false
        waitFor("in order") { !queue.isShuffled && ids() == listOf(1L, 2L, 3L, 4L) }
        send(C.TOGGLE_SHUFFLE)
        waitFor("the app's button shows in the car too") { controller.shuffleModeEnabled }
    }

    @Test fun repeatFromACarIsTheAppsRepeat() {
        start()
        play(1, 2)
        controller.repeatMode = Player.REPEAT_MODE_ONE
        waitFor("repeat one") { queue.repeat == RepeatMode.One }
        waitFor("stored") { runBlocking { settings.settings.first().repeatMode } == RepeatMode.One }
        assertEquals(Player.REPEAT_MODE_ONE, controller.repeatMode)
    }

    /** P-19: an alarm repeats its music; that is not the user's choice for the next morning. */
    @Test fun aRepeatModeForTheMomentIsNotRemembered() {
        start()
        play(1, 2)
        send(C.SET_REPEAT) { putString(C.ARG_NAME, RepeatMode.All.name) }
        waitFor("repeat all") { queue.repeat == RepeatMode.All }
        settle()
        assertEquals(RepeatMode.Off, runBlocking { settings.settings.first().repeatMode })
    }

    @Test fun theLastSongEndsPlaybackAndKeepsTheQueue() {
        start()
        play(1, 2, startAt = 2)
        seekTo(SONG_MS - 100L)
        waitFor("the end") { !controller.isPlaying }
        assertEquals(listOf(1L, 2L), ids())
    }

    // ---- songs that leave the queue ----

    private fun hide(id: Long) {
        val library = get<LibraryRepository>(LibraryRepository::class.java) as FakeLibrary
        runBlocking { settings.hideSong(library.getSong(id)!!.filePath) }
        library.hide(id)
    }

    @Test fun removingTheSongThatPlaysGoesOnWithTheNext() {
        start()
        play(1, 2, 3, startAt = 2)
        send(C.REMOVE) { putLong(C.ARG_UID, uid(2)) }
        waitFor("the next song") { ids() == listOf(1L, 3L) && current() == 3L && controller.mediaMetadata.title == "Song 3" }
        waitFor("playing") { controller.isPlaying }
    }

    @Test fun removingTheLastSongWhileItPlaysStops() {
        start()
        play(1, 2, startAt = 2)
        send(C.REMOVE) { putLong(C.ARG_UID, uid(2)) }
        waitFor("removed") { ids() == listOf(1L) }
        settle()
        assertFalse(controller.playWhenReady)
    }

    @Test fun removingTheLastSongGoesRoundWithRepeatAll() {
        start()
        play(1, 2, 3, startAt = 3)
        send(C.SET_REPEAT) { putString(C.ARG_NAME, RepeatMode.All.name) }
        waitFor("repeat all") { queue.repeat == RepeatMode.All }
        send(C.REMOVE) { putLong(C.ARG_UID, uid(3)) }
        waitFor("the first song") { ids() == listOf(1L, 2L) && current() == 1L }
        waitFor("playing") { controller.isPlaying }
    }

    @Test fun removingTheSongOnRepeatOneGoesOnWithTheNext() {
        start()
        play(1, 2)
        send(C.SET_REPEAT) { putString(C.ARG_NAME, RepeatMode.One.name) }
        waitFor("repeat one") { queue.repeat == RepeatMode.One }
        send(C.REMOVE) { putLong(C.ARG_UID, uid(1)) }
        waitFor("the next song") { current() == 2L && controller.isPlaying }
        assertEquals(RepeatMode.One, queue.repeat)
    }

    @Test fun removingTheOnlySongEmptiesThePlayer() {
        start()
        play(1)
        send(C.REMOVE) { putLong(C.ARG_UID, uid(1)) }
        waitFor("empty") { ids().isEmpty() && controller.mediaItemCount == 0 }
        assertFalse(controller.playWhenReady)
    }

    @Test fun hidingTheSongThatPlaysGoesOnWithTheNext() {
        start()
        play(1, 2, 3)
        hide(1)
        waitFor("the next song") { ids() == listOf(2L, 3L) && current() == 2L && controller.isPlaying }
        assertNull(extras.playbackError)
    }

    @Test fun aSongHiddenEarlierIsSkippedWhenTheQueueGetsThere() {
        start()
        play(1, 2, 3)
        hide(2)
        waitFor("out of the queue") { ids() == listOf(1L, 3L) && controller.mediaItemCount == 2 }
        assertEquals(1L, current())
        send(C.SKIP_NEXT)
        waitFor("the song after it") { current() == 3L && controller.isPlaying }
        assertNull(extras.playbackError)
    }

    // ---- the session of last time ----

    private suspend fun save(song: Long, queue: List<Long>, original: List<Long> = queue, positionMs: Long = 0) =
        get<PlaybackStateStore>(PlaybackStateStore::class.java)
            .save(SavedPlaybackState(song, queue, original, positionMs, isShuffled = queue != original))

    @Test fun comesBackPausedWhereItWas() {
        start { save(2, listOf(3, 2, 1), original = listOf(1, 2, 3), positionMs = 12_000) }
        waitFor("the queue") { ids() == listOf(3L, 2L, 1L) }
        waitFor("the position") { controller.currentPosition == 12_000L }
        assertEquals(2L, current())
        assertTrue(queue.isShuffled)
        assertFalse(controller.playWhenReady)
        send(C.TOGGLE_SHUFFLE)
        waitFor("the order from before the shuffle") { ids() == listOf(1L, 2L, 3L) }
    }

    @Test fun twoQuickMovesBothCount() {
        start()
        play(1, 2, 3, 4, 5, 6)
        val uids = (1L..6L).map { uid(it) }
        // The second one is sent before the first one shows in the queue.
        send(C.MOVE) { putLong(C.ARG_UID, uids[1]); putLong(C.ARG_ABOVE, uids[4]) }
        send(C.MOVE) { putLong(C.ARG_UID, uids[2]); putLong(C.ARG_ABOVE, uids[5]) }
        waitFor("both moved") { ids() == listOf(1L, 4L, 5L, 2L, 6L, 3L) }
    }

    @Test fun aQueueSortedByHandComesBackInThatOrder() {
        start()
        play(1, 2, 3)
        send(C.MOVE) { putLong(C.ARG_UID, uid(3)) }
        waitFor("moved") { ids() == listOf(3L, 1L, 2L) }
        send(C.SKIP_NEXT)
        waitFor("the last song") { current() == 2L }
        restart()
        waitFor("the queue") { ids().isNotEmpty() }
        assertEquals(listOf(3L, 1L, 2L), ids())
        assertEquals(2L, current())
        assertFalse(queue.isShuffled)
    }

    @Test fun aSongThatIsQueuedTwiceComesBackAtTheSamePlace() {
        start()
        send(C.SET_QUEUE) { putLongArray(C.ARG_IDS, longArrayOf(1, 2, 1, 3)); putLong(C.ARG_START_SONG, 2) }
        waitFor("the queue") { ids() == listOf(1L, 2L, 1L, 3L) && controller.isPlaying }
        send(C.SKIP_NEXT)
        waitFor("the second one") { queue.currentIndex == 2 }
        restart()
        waitFor("the queue") { ids() == listOf(1L, 2L, 1L, 3L) }
        assertEquals(2, queue.currentIndex)
    }

    /** Plays from a playlist count for it, after a restart too. */
    @Test fun theQueueStillBelongsToItsPlaylist() {
        start()
        send(C.SET_QUEUE) { putLongArray(C.ARG_IDS, longArrayOf(1, 2)); putString(C.ARG_PLAYLIST, "p1") }
        waitFor("playing") { controller.isPlaying }
        restart()
        waitFor("the queue") { ids() == listOf(1L, 2L) }
        assertEquals("p1", queue.playlistContext)
    }

    @Test fun songsThatAreGoneAreLeftOutOfTheOldQueue() {
        start(songs = 3) { save(2, listOf(1, 9, 2)) }
        waitFor("the queue") { ids() == listOf(1L, 2L) }
    }

    @Test fun staysEmptyWhenTheSettingIsOff() {
        start { save(2, listOf(1, 2)); settings.setRestoreLastPlayedSong(false) }
        settle()
        assertEquals(emptyList<Long>(), ids())
    }

    @Test fun aTapWinsOverTheOldQueue() {
        start { save(1, listOf(1, 2)) }
        play(3, 4)
        settle()
        assertEquals(listOf(3L, 4L), ids())
    }

    @Test fun whatPlaysIsSaved() {
        start()
        play(1, 2, 3)
        send(C.SKIP_NEXT)
        waitFor("the second song") { current() == 2L && controller.mediaMetadata.title == "Song 2" }
        seekTo(5_000)
        controller.pause()
        waitFor("saved") { saved?.songId == 2L && saved!!.positionMs >= 5_000 }
        assertEquals(listOf(1L, 2L, 3L), saved!!.queueIds)
    }

    // ---- the diary ----

    private fun diary() = runBlocking { get<StatsRepository>(StatsRepository::class.java).playEventsBetween(0, Long.MAX_VALUE) }

    /** Plays on to [positionMs]. */
    private fun listenTo(positionMs: Long) = waitFor("$positionMs ms") { controller.currentPosition >= positionMs }

    /** The controller runs up to a second ahead of the player here. */
    private fun assertHeard(ms: Long, playedMs: Long) = assertTrue("heard $playedMs of $ms ms", playedMs in ms - 1_000..ms + 1_000)

    @Test fun theLastSongIsInTheDiaryAsSoonAsItIsPaused() {
        start()
        play(1, 2)
        listenTo(4_000)
        controller.pause()
        waitFor("the diary") { diary().isNotEmpty() }
        assertEquals(1L, diary().single().songId)
        assertHeard(4_000, diary().single().playedMs)
    }

    @Test fun closingThePlayerWhileItPlaysKeepsThePlay() {
        start()
        play(1, 2)
        listenTo(4_000)
        controller.release()
        service.destroy()
        waitFor("the diary") { diary().isNotEmpty() }
        assertHeard(4_000, diary().single().playedMs)
    }

    /** Both songs sit at the start of their queue, so the player's index is the same before and after. */
    @Test fun tappingAnotherSongKeepsTheTimeHeard() {
        start()
        play(1)
        listenTo(4_000)
        play(3)
        waitFor("the diary") { diary().isNotEmpty() }
        assertEquals(1L, diary().single().songId)
        assertHeard(4_000, diary().single().playedMs)
    }

    @Test fun aSongBroughtBackButNotPlayedIsNotInTheDiary() {
        start { save(2, listOf(1, 2), positionMs = 12_000) }
        waitFor("the queue") { ids() == listOf(1L, 2L) }
        play(3)
        listenTo(2_000)
        controller.pause()
        waitFor("the diary") { diary().isNotEmpty() }
        settle()
        assertEquals(listOf(3L), diary().map { it.songId })
    }

    // ---- closing ----

    @Test fun closingClearsTheQueueTheSavedSessionAndTheWidget() {
        start()
        play(1, 2)
        controller.pause()
        waitFor("saved") { saved != null }
        waitFor("on the widget") { WidgetStateStore.load(app).title == "Song 1" }
        send(C.CLOSE_PLAYER)
        waitFor("empty") { ids().isEmpty() && controller.mediaItemCount == 0 }
        settle()
        assertNull(saved)
        assertEquals(WidgetState.EMPTY, WidgetStateStore.load(app))
        assertFalse(controller.isPlaying)
    }

    @Test fun undoAfterClosingBringsTheQueueBackPaused() {
        start()
        play(1, 2, 3, startAt = 2)
        val before = queue
        send(C.CLOSE_PLAYER)
        waitFor("empty") { ids().isEmpty() }
        send(C.RESTORE_QUEUE) { putString(C.ARG_QUEUE_JSON, C.encodeQueue(before)); putLong(C.ARG_POSITION, 7_000) }
        waitFor("the queue") { ids() == listOf(1L, 2L, 3L) && controller.currentPosition == 7_000L }
        assertEquals(2L, current())
        assertFalse(controller.playWhenReady)
    }

    @Test fun swipingTheAppAwayStopsOnlyWhenKeepPlayingIsOff() {
        start { settings.setKeepPlayingOnClose(true) }
        play(1, 2)
        service.get().onTaskRemoved(Intent())
        settle()
        assertTrue(controller.playWhenReady)
        assertFalse(shadowOf(service.get()).isStoppedBySelf)
        runBlocking { settings.setKeepPlayingOnClose(false) }
        settle()
        service.get().onTaskRemoved(Intent())
        waitFor("stopped") { shadowOf(service.get()).isStoppedBySelf && !controller.playWhenReady }
        waitFor("the session stays") { saved?.queueIds == listOf(1L, 2L) }
    }

    // ---- edits in the library ----

    private val library get() = get<LibraryRepository>(LibraryRepository::class.java) as FakeLibrary

    @Test fun anEditedTitleShowsEverywhereWithoutAnInterruption() {
        start()
        play(1, 2)
        seekTo(20_000)
        waitFor("there") { controller.currentPosition >= 20_000 }
        waitFor("on the widget") { WidgetStateStore.load(app).title == "Song 1" }
        library.change(1) { it.copy(title = "New title", artist = "New artist") }
        library.change(2) { it.copy(title = "Next title") }
        waitFor("the new title") { controller.mediaMetadata.title == "New title" }
        assertEquals("New artist", controller.mediaMetadata.artist)
        waitFor("on the widget") { WidgetStateStore.load(app).title == "New title" }
        assertTrue(controller.isPlaying)
        assertTrue(controller.currentPosition >= 20_000)
        send(C.SKIP_NEXT)
        waitFor("the next song") { controller.mediaMetadata.title == "Next title" }
    }

    @Test fun aSongThatWasMovedStillPlaysWhenItsTurnComes() {
        start()
        play(1, 2, 3)
        val moved = File(app.cacheDir, "moved.wav")
        File(app.cacheDir, "2.wav").renameTo(moved)
        library.change(2) { it.copy(filePath = moved.path) }
        waitFor("the new place") { loadedUri(1) == moved.path }
        assertEquals(1L, current())
        assertTrue(controller.isPlaying)
        send(C.SKIP_NEXT)
        waitFor("the moved song") { current() == 2L && controller.isPlaying }
        assertNull(extras.playbackError)
    }

    private fun loadedUri(index: Int) = session()!!.player.getMediaItemAt(index).localConfiguration?.uri?.path

    // ---- files that do not play ----

    @Test fun aBrokenFileIsSkipped() {
        start(broken = setOf(2))
        play(1, 2, 3)
        send(C.SKIP_NEXT)
        waitFor("the song after it") { current() == 3L && controller.isPlaying }
        val error = checkNotNull(extras.playbackError)
        assertEquals(2L, error.songId)
        assertFalse(error.stopped)
    }

    @Test fun aQueueOfBrokenFilesStopsInsteadOfSpinning() {
        start(broken = setOf(1, 2, 3)) { settings.setRepeatMode(RepeatMode.All) }
        waitFor("repeat all") { queue.repeat == RepeatMode.All }
        send(C.SET_QUEUE) { putLongArray(C.ARG_IDS, longArrayOf(1, 2, 3)); putLong(C.ARG_START_SONG, 1) }
        waitFor("the end") { extras.playbackError?.stopped == true }
        assertEquals(3L, extras.playbackError!!.id)
        assertEquals("one run of errors, one message", 3, extras.playbackError!!.inARow)
        assertFalse(controller.playWhenReady)
        assertEquals(listOf(1L, 2L, 3L), ids())
    }

    // ---- sleep timer ----

    @Test fun theSleepTimerCountsAndStops() {
        start()
        play(1, 2)
        send(C.SLEEP_START) { putLong(C.ARG_SECONDS, 600) }
        waitFor("counting") { extras.sleep is SleepTimerUiState.Countdown }
        send(C.SLEEP_STOP)
        waitFor("off") { extras.sleep == SleepTimerUiState.Inactive }
        assertTrue(controller.playWhenReady)
        send(C.SLEEP_START) { putLong(C.ARG_SECONDS, 600) }
        waitFor("counting") { extras.sleep is SleepTimerUiState.Countdown }
        send(C.CLOSE_PLAYER)
        waitFor("closing ends it") { extras.sleep == SleepTimerUiState.Inactive }
    }

    @Test fun theSleepTimerPausesWhenItRunsOut() {
        start()
        play(1, 2)
        send(C.SLEEP_START) { putLong(C.ARG_SECONDS, 1) }
        waitFor("paused") { !controller.playWhenReady }
        assertEquals(listOf(1L, 2L), ids())
    }

    // ---- favorite and headset buttons ----

    @Test fun theFavoriteButtonMarksTheSongThatPlays() {
        start()
        play(1, 2)
        send(C.TOGGLE_FAVORITE)
        val favorites = get<FavoritesRepository>(FavoritesRepository::class.java)
        waitFor("the favorite") { runBlocking { favorites.favoriteSongs.first() }.keys == setOf(1L) }
    }

    private fun pressHeadsetButton() {
        for (action in listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) {
            controller.sendMediaButton(action)
        }
        idle()
    }

    private fun MediaController.sendMediaButton(action: Int) {
        val intent = Intent(Intent.ACTION_MEDIA_BUTTON).setClass(app, SonoraPlaybackService::class.java)
            .putExtra(Intent.EXTRA_KEY_EVENT, KeyEvent(action, KeyEvent.KEYCODE_HEADSETHOOK))
        service.get().onStartCommand(intent, 0, 1)
    }

    @Test fun aRemappedTriplePressDoesWhatWasPicked() {
        start { settings.setHeadsetTriplePress(HeadsetAction.Next) } // without it: the previous song
        play(1, 2, 3, startAt = 2)
        settle()
        repeat(3) { pressHeadsetButton() }
        waitFor("the next song") { current() == 3L }
        assertTrue(controller.playWhenReady)
    }

    // ---- the wake-up alarm ----

    @Test fun anAlarmPlaysAtTheAlarmVolumeAndMusicAtItsOwnAgain() {
        start()
        waitFor("music") { controller.audioAttributes.usage == Media3.USAGE_MEDIA }
        send(C.SET_ALARM_SOUND) { putBoolean(C.ARG_ENABLED, true) }
        play(1, 2)
        waitFor("the alarm") { controller.audioAttributes.usage == Media3.USAGE_ALARM }
        send(C.SET_ALARM_SOUND) { putBoolean(C.ARG_ENABLED, false) }
        waitFor("music again") { controller.audioAttributes.usage == Media3.USAGE_MEDIA }
        assertTrue(controller.playWhenReady)
    }

    // ---- other apps ----

    /** A controller of another installed app that holds no permission. */
    private fun otherApp(): MediaController {
        val name = "com.example.other"
        shadowOf(app.packageManager).installPackage(
            PackageInfo().apply { packageName = name; applicationInfo = ApplicationInfo().apply { packageName = name; uid = OTHER_UID } },
        )
        val context = object : ContextWrapper(app) {
            override fun getPackageName() = name
            override fun getApplicationContext() = this
        }
        ShadowBinder.setCallingUid(OTHER_UID)
        try {
            val future = MediaController.Builder(context, checkNotNull(session()).token).buildAsync()
            waitFor("the other app") { future.isDone }
            return future.get().also { others += it }
        } finally {
            ShadowBinder.reset()
        }
    }

    private fun loaded() = List(controller.mediaItemCount) { controller.getMediaItemAt(it).mediaId }

    @Test fun anotherAppCanPlayPauseSeekAndSkip() {
        start()
        play(1, 2)
        val other = otherApp()
        other.pause()
        waitFor("paused") { !controller.playWhenReady }
        other.seekTo(30_000)
        waitFor("the seek") { controller.currentPosition >= 30_000 }
        other.play()
        waitFor("playing") { controller.isPlaying }
        other.seekToNext()
        waitFor("the next song") { current() == 2L }
    }

    @Test fun anotherAppCannotChangeWhatPlays() {
        start()
        play(1, 2)
        val before = loaded()
        val other = otherApp()
        assertFalse(other.isCommandAvailable(Player.COMMAND_SET_MEDIA_ITEM))
        assertFalse(other.isCommandAvailable(Player.COMMAND_CHANGE_MEDIA_ITEMS))
        assertFalse(other.isCommandAvailable(Player.COMMAND_SET_VOLUME))
        assertFalse(other.isSessionCommandAvailable(C.command(C.SET_QUEUE)))
        other.setMediaItem(MediaItem.fromUri("https://other.invalid/a.mp3"))
        other.clearMediaItems()
        settle()
        assertEquals(before, loaded())
    }

    @Test fun anotherAppGetsNoMoreAfterAJam() {
        start()
        play(1, 2)
        val other = otherApp()
        val own = C.encodeQueue(queue)
        send(C.SET_MIRROR) { putLongArray(C.ARG_IDS, longArrayOf(3, 4)); putBoolean(C.ARG_PLAY, true) }
        waitFor("no seeking in a Jam") { !other.isCommandAvailable(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM) }
        assertTrue(other.isCommandAvailable(Player.COMMAND_PLAY_PAUSE))
        send(C.END_MIRROR) { putString(C.ARG_QUEUE_JSON, own) }
        waitFor("seeking again") { other.isCommandAvailable(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM) }
        assertFalse(other.isCommandAvailable(Player.COMMAND_SET_MEDIA_ITEM))
        assertFalse(other.isCommandAvailable(Player.COMMAND_CHANGE_MEDIA_ITEMS))
    }

    /** Apps with notification access count as trusted and have every player command. */
    @Test fun noControllerCanLoadItsOwnAddress() {
        start()
        play(1, 2)
        val before = loaded()
        controller.setMediaItem(MediaItem.fromUri("https://other.invalid/a.mp3"))
        controller.addMediaItem(MediaItem.fromUri("file:///sdcard/DCIM/a.jpg"))
        settle()
        val inPlayer = checkNotNull(session()).player.let { p -> List(p.mediaItemCount) { p.getMediaItemAt(it).mediaId } }
        assertEquals(before, inPlayer)
    }

    /** Any app can start the service with the intent of a notification button. */
    private fun notificationButton(command: String, extras: Bundle = Bundle()) {
        val intent = Intent("androidx.media3.session.CUSTOM_NOTIFICATION_ACTION")
            .setClass(app, SonoraPlaybackService::class.java)
            .putExtra("androidx.media3.session.EXTRAS_KEY_CUSTOM_NOTIFICATION_ACTION", command)
            .putExtra("androidx.media3.session.EXTRAS_KEY_CUSTOM_NOTIFICATION_ACTION_EXTRAS", extras)
        service.get().onStartCommand(intent, 0, 1)
        settle()
    }

    @Test fun aNotificationButtonIntentOnlyDoesWhatTheButtonsDo() {
        start()
        play(1, 2)
        notificationButton(C.SET_QUEUE, Bundle().apply { putLongArray(C.ARG_IDS, longArrayOf(3)) })
        assertEquals(listOf(1L, 2L), ids())
        notificationButton(C.TOGGLE_FAVORITE)
        val favorites = get<FavoritesRepository>(FavoritesRepository::class.java)
        waitFor("the favorite") { runBlocking { favorites.favoriteSongs.first() }.keys == setOf(1L) }
    }

    // ---- Jam guest ----

    @Test fun aJamNeverTouchesTheGuestsOwnSession() {
        start()
        play(1, 2)
        send(C.SET_MIRROR) { putLongArray(C.ARG_IDS, longArrayOf(3, 4)); putInt(C.ARG_INDEX, 1); putBoolean(C.ARG_PLAY, true) }
        waitFor("the host's queue") { ids() == listOf(3L, 4L) && current() == 4L }
        waitFor("playing") { controller.isPlaying }
        controller.pause()
        settle()
        assertEquals(listOf(1L, 2L), saved?.queueIds)
        send(C.CLOSE_PLAYER)
        waitFor("empty") { ids().isEmpty() }
        settle()
        assertEquals("closing in a Jam keeps the own queue", listOf(1L, 2L), saved?.queueIds)
    }

    @Test fun afterAJamTheOwnQueueIsBackPaused() {
        start()
        play(1, 2, startAt = 2)
        val own = queue
        send(C.SET_MIRROR) { putLongArray(C.ARG_IDS, longArrayOf(3)); putInt(C.ARG_INDEX, 0); putBoolean(C.ARG_PLAY, true) }
        waitFor("the host's queue") { ids() == listOf(3L) }
        send(C.SET_MIRROR_RATE) { putFloat(C.ARG_VALUE, 1.5f); putFloat(C.ARG_PITCH, 1f) }
        waitFor("the host's speed") { controller.playbackParameters.speed == 1.5f }
        send(C.END_MIRROR) { putString(C.ARG_QUEUE_JSON, C.encodeQueue(own)); putLong(C.ARG_POSITION, 9_000) }
        waitFor("the own queue") { ids() == listOf(1L, 2L) && controller.currentPosition == 9_000L }
        assertEquals(2L, current())
        assertFalse(controller.playWhenReady)
        assertEquals(1f, controller.playbackParameters.speed)
    }

    // ---- effects saved for one song (PLAY-33) ----

    private val songEffects get() = get<SongEffectsBus>(SongEffectsBus::class.java).now.value
    private val speed get() = controller.playbackParameters.speed
    private fun queueEffects() = runBlocking { SongEffects.of(settings.settings.first()) }
    private fun setSpeed(value: Float) = send(C.SET_SPEED) { putFloat(C.ARG_VALUE, value) }
    private fun skipTo(song: Long) {
        send(C.SKIP_TO) { putLong(C.ARG_UID, uid(song)) }
        waitFor("song $song") { current() == song && controller.mediaMetadata.title == "Song $song" }
    }
    private suspend fun savedFor(song: Long, effects: SongEffects) =
        get<SongEffectsRepository>(SongEffectsRepository::class.java).save(song, File(app.cacheDir, "$song.wav").path, effects)

    @Test fun savedEffectsPlayOnlyOnTheirSongAndAfterARestart() {
        start { savedFor(2, SongEffects(speed = 0.85, warmth = true)) }
        play(1, 2, 3)
        settle()
        assertEquals(1f, speed)
        skipTo(2)
        waitFor("the saved speed") { speed == 0.85f && songEffects.status == SongEffectsStatus.Saved }
        controller.pause()
        settle()
        restart()
        waitFor("the saved speed again") { current() == 2L && speed == 0.85f }
        skipTo(3)
        waitFor("the queue's speed") { speed == 1f }
        assertEquals(SongEffects(), queueEffects())
    }

    @Test fun effectsSetForTheQueueWinUnlessTheSettingSaysOtherwise() {
        start { savedFor(2, SongEffects(speed = 0.85)) }
        play(1, 2, 3)
        setSpeed(1.2f)
        waitFor("the queue's speed") { speed == 1.2f }
        skipTo(2)
        settle()
        assertEquals(1.2f, speed)
        assertEquals(SongEffectsStatus.QueueWins, songEffects.status)
        setSpeed(1f) // on the way to another value: the saved ones do not jump in
        settle()
        assertEquals(1f, speed)
        setSpeed(1.2f)
        settle()
        runBlocking { settings.setSongEffectsOverride(true) }
        waitFor("the saved speed") { speed == 0.85f }
        skipTo(3)
        waitFor("the queue's speed again") { speed == 1.2f }
        skipTo(2)
        waitFor("the saved speed again") { speed == 0.85f }
    }

    @Test fun whatTheQueuePlaysCanBeSavedForOneSong() {
        start()
        play(1, 2)
        setSpeed(0.85f)
        send(C.SET_WARMTH) { putBoolean(C.ARG_ENABLED, true) }
        send(C.SAVE_SONG_EFFECTS) { putLong(C.ARG_SONG, 2) } // not the song that plays
        send(C.SAVE_SONG_EFFECTS) { putLong(C.ARG_SONG, 1) }
        waitFor("saved") { songEffects.status == SongEffectsStatus.SameAsQueue }
        val all = runBlocking { get<SongEffectsRepository>(SongEffectsRepository::class.java).effects.first() }
        assertEquals(setOf(1L), all.keys)
        assertEquals(0.85, all.getValue(1).speed, 0.001)
        assertTrue(all.getValue(1).warmth)
        skipTo(2)
        assertEquals("the queue goes on with its own", 0.85f, speed)
        send(C.RESET_EFFECTS)
        waitFor("no effects") { speed == 1f && queueEffects() == SongEffects() }
        skipTo(1)
        waitFor("the saved ones") { speed == 0.85f }
        send(C.RESET_SONG_EFFECTS) { putLong(C.ARG_SONG, 1) }
        waitFor("none again") { speed == 1f && songEffects.status == SongEffectsStatus.None }
    }

    @Test fun changesToASongsEffectsLastForThisTurnUntilSaved() {
        start { savedFor(1, SongEffects(speed = 0.85)) }
        play(1, 2)
        waitFor("the saved speed") { speed == 0.85f }
        setSpeed(1.3f)
        waitFor("the change") { speed == 1.3f && songEffects.status == SongEffectsStatus.Changed }
        assertEquals("the queue is not touched", SongEffects(), queueEffects())
        skipTo(2)
        waitFor("the queue's speed") { speed == 1f }
        skipTo(1)
        waitFor("the saved speed again") { speed == 0.85f }
        setSpeed(1.3f)
        send(C.SAVE_SONG_EFFECTS) { putLong(C.ARG_SONG, 1) }
        waitFor("saved") { songEffects.status == SongEffectsStatus.Saved && speed == 1.3f }
    }

    @Test fun aJamCanLeaveSavedEffectsOut() {
        start { savedFor(1, SongEffects(speed = 0.85)) }
        play(1, 2)
        waitFor("the saved speed") { speed == 0.85f }
        val bus = get<SongEffectsBus>(SongEffectsBus::class.java)
        bus.allowed.value = false
        waitFor("the queue's speed") { speed == 1f && songEffects.status == SongEffectsStatus.OffInJam }
        bus.allowed.value = true
        waitFor("the saved speed again") { speed == 0.85f }
        // As a guest: the host's speed, whatever is saved here.
        send(C.SET_MIRROR) { putLongArray(C.ARG_IDS, longArrayOf(1, 3)); putInt(C.ARG_INDEX, 0); putBoolean(C.ARG_PLAY, true) }
        waitFor("the host's queue") { ids() == listOf(1L, 3L) }
        send(C.SET_MIRROR_RATE) { putFloat(C.ARG_VALUE, 1.5f); putFloat(C.ARG_PITCH, 1f) }
        waitFor("the host's speed") { speed == 1.5f }
        settle()
        assertEquals(SongEffectsStatus.None, songEffects.status)
    }

    /** What Android tells the app that has the audio: another app takes it for a moment, or gives it back. */
    private fun audioFocus(change: Int) {
        val audio = shadowOf(app.getSystemService(AudioManager::class.java))
        val request = checkNotNull(audio.lastAudioFocusRequest) { "nobody asked for the audio" }
        val listener = request.listener ?: checkNotNull(request.audioFocusRequest).let {
            AudioFocusRequest::class.java.getDeclaredMethod("getOnAudioFocusChangeListener").apply { isAccessible = true }.invoke(it)
                as AudioManager.OnAudioFocusChangeListener
        }
        listener.onAudioFocusChange(change)
        idle()
    }

    private fun aCallInterrupts(pauseOnDuck: Boolean) {
        start { settings.setPauseOnDuck(pauseOnDuck) }
        send(C.SET_MIRROR) { putLongArray(C.ARG_IDS, longArrayOf(1, 2)); putInt(C.ARG_INDEX, 0); putBoolean(C.ARG_PLAY, true) }
        waitFor("playing") { controller.isPlaying }
        assertFalse(extras.interrupted)
        audioFocus(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT)
        waitFor("the call") { extras.interrupted && !controller.isPlaying }
        audioFocus(AudioManager.AUDIOFOCUS_GAIN)
        waitFor("the end of the call") { !extras.interrupted }
        assertEquals("not a pause the user has to end", 0L, extras.systemPauseId)
    }

    @Test fun aCallIsReportedToTheJam() = aCallInterrupts(pauseOnDuck = false)

    @Test fun aCallIsReportedToTheJamWithPauseForNotifications() = aCallInterrupts(pauseOnDuck = true)

    private fun audioLostDuringACall(pauseOnDuck: Boolean) {
        start { settings.setPauseOnDuck(pauseOnDuck) }
        send(C.SET_MIRROR) { putLongArray(C.ARG_IDS, longArrayOf(1, 2)); putInt(C.ARG_INDEX, 0); putBoolean(C.ARG_PLAY, true) }
        waitFor("playing") { controller.isPlaying }
        val seen = mutableListOf<C.Extras>()
        audioFocus(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT)
        waitFor("the call") { extras.interrupted }
        audioFocus(AudioManager.AUDIOFOCUS_LOSS)
        waitFor("the loss") { seen += extras; !extras.interrupted }
        // Never "over" without the pause: the Jam would start the music over the other app.
        assertTrue("$seen", seen.all { it.interrupted || it.systemPauseId == 1L })
        assertEquals(1L, extras.systemPauseId)
    }

    @Test fun audioLostForGoodDuringACallIsAPause() = audioLostDuringACall(pauseOnDuck = false)

    @Test fun audioLostForGoodDuringACallIsAPauseWithPauseForNotifications() = audioLostDuringACall(pauseOnDuck = true)

    /** How the first song ends with *Overlap* on: a jump some seconds early, or by itself at its end. */
    private fun songChangeWithOverlap(): Int {
        start {
            settings.setOverlapCrossfade(true)
            settings.setFadeBetweenSongsSeconds(2)
        }
        play(1, 2)
        var reason: Int? = null
        controller.addListener(object : Player.Listener {
            // Not the position jump: the player corrects its place right after it, and Media3 may send only the later of the two.
            override fun onMediaItemTransition(item: MediaItem?, r: Int) { reason = r }
        })
        seekTo(SONG_MS - 9_000L)
        waitFor("the next song") { reason != null }
        return checkNotNull(reason)
    }

    @Test fun overlapMovesOnEarly() = assertEquals(Player.MEDIA_ITEM_TRANSITION_REASON_SEEK, songChangeWithOverlap())

    @Test fun aJamHostPlaysSongsToTheirEndDespiteOverlap() {
        JamClipPolicy.jamActive = true
        try {
            assertEquals(Player.MEDIA_ITEM_TRANSITION_REASON_AUTO, songChangeWithOverlap())
        } finally {
            JamClipPolicy.jamActive = false
        }
    }

    @Test fun skippingInAJamAsksTheHost() {
        start()
        send(C.SET_MIRROR) { putLongArray(C.ARG_IDS, longArrayOf(1, 2)); putInt(C.ARG_INDEX, 0); putBoolean(C.ARG_PLAY, true) }
        waitFor("the host's queue") { current() == 1L }
        send(C.SKIP_NEXT)
        settle()
        assertEquals(1L, current())
    }

    // ---- the service itself ----

    @Test fun aStoppedServiceSavesAndTheNextOneGoesOn() {
        start()
        play(1, 2, 3)
        seekTo(20_000)
        waitFor("there") { controller.currentPosition >= 20_000 }
        restart()
        assertTrue(saved!!.positionMs >= 20_000)
        waitFor("the queue") { ids() == listOf(1L, 2L, 3L) && controller.currentPosition >= 20_000 }
        assertFalse(controller.playWhenReady)
        assertEquals(Player.REPEAT_MODE_OFF, controller.repeatMode)
    }

    private companion object {
        const val SONG_MS = 2 * 60 * 60 * 1000
        const val OTHER_UID = 12_345
    }
}
