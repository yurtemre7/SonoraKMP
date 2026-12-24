package de.yurtemre.sonora.alarm

import android.Manifest
import android.app.Application
import android.app.NotificationManager
import android.content.Intent
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.net.Uri
import android.os.Looper
import android.provider.Settings
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import de.yurtemre.sonora.MainActivity
import de.yurtemre.sonora.playback.api.PlaybackConnection
import de.yurtemre.sonora.playback.api.PlayerUiState
import de.yurtemre.sonora.playback.api.QueueItemUi
import de.yurtemre.sonora.playback.api.QueueUiState
import de.yurtemre.sonora.shared.alarm.Alarm
import de.yurtemre.sonora.shared.alarm.AlarmSource
import de.yurtemre.sonora.shared.alarm.AlarmsData
import de.yurtemre.sonora.shared.model.RepeatMode
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.testing.FakePlayback
import de.yurtemre.sonora.testing.startTestKoin
import de.yurtemre.sonora.testing.testSong
import java.time.Duration
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.stopKoin
import org.koin.java.KoinJavaComponent.get
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ServiceController
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowMediaPlayer
import org.robolectric.shadows.util.DataSource

/** Whether something is heard when an alarm rings: the music, or else the phone's own alarm sound. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class AlarmServiceTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val yesterday = testSong(1, "Yesterday's song")
    private val wakeUp = testSong(2, "Wake up")
    private val playback = PlayerWithASong(yesterday)
    private lateinit var service: ServiceController<AlarmService>
    private val systemSounds = mutableListOf<MediaPlayer>()

    @Before fun setUp() {
        val sound = Uri.parse("content://settings/system/alarm_alert_test")
        Settings.System.putString(app.contentResolver, Settings.System.ALARM_ALERT, sound.toString())
        ShadowMediaPlayer.addMediaInfo(DataSource.toDataSource(app, sound), ShadowMediaPlayer.MediaInfo(60_000, 0))
        ShadowMediaPlayer.setCreateListener { player, _ -> systemSounds += player }
        startTestKoin(app, listOf(yesterday, wakeUp), playback)
    }

    @After fun tearDown() {
        if (::service.isInitialized) service.destroy()
        stopKoin()
        ShadowMediaPlayer.resetStaticState()
    }

    private fun ring(source: AlarmSource = AlarmSource.Song(2), fadeInSec: Int = 0) {
        get<AlarmStore>(AlarmStore::class.java).update {
            AlarmsData(alarms = listOf(Alarm("a", 7, 0, source = source, fadeInSec = fadeInSec)))
        }
        service = Robolectric.buildService(AlarmService::class.java, intent(AlarmService.ACTION_RING)).create().startCommand(0, 1)
    }

    private fun intent(action: String) =
        Intent(app, AlarmService::class.java).setAction(action).putExtra(AlarmService.EXTRA_ALARM_ID, "a")

    private fun pass(seconds: Int) = repeat(seconds * 10) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100)) }

    private fun waitFor(what: String, condition: () -> Boolean) {
        val end = System.currentTimeMillis() + 10_000
        while (!condition()) {
            if (System.currentTimeMillis() > end) fail("timed out: $what")
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(5)
        }
    }

    private val systemSoundRings get() = systemSounds.any { runCatching { it.isPlaying }.getOrDefault(false) }

    @Test fun musicThatPlaysIsEnough() {
        playback.canPlay = true
        ring()
        waitFor("the music") { playback.asked }
        pass(seconds = 60)
        assertFalse(systemSoundRings)
        assertTrue(playback.isPlaying)
    }

    /** P-4: the old song's position (2:00) was taken for the alarm being heard. */
    @Test fun anOldPausedSongDoesNotCountAsHeard() {
        ring()
        waitFor("the music") { playback.asked }
        pass(seconds = 15)
        assertTrue(systemSoundRings)
    }

    @Test fun anOldSongThatPlaysOnDoesNotCountAsHeard() {
        playback.start()
        ring()
        waitFor("the music") { playback.asked }
        pass(seconds = 15)
        assertTrue(systemSoundRings)
    }

    @Test fun theSystemSoundTakesOverWhenTheMusicBreaksOff() {
        playback.canPlay = true
        ring()
        waitFor("the music") { playback.asked }
        pass(seconds = 20)
        playback.breakOff()
        pass(seconds = 2)
        assertTrue(systemSoundRings)
    }

    @Test fun theSystemSoundTakesOverWhenTheMusicHangs() {
        playback.canPlay = true
        ring()
        waitFor("the music") { playback.asked }
        pass(seconds = 20)
        playback.hangs = true
        pass(seconds = 15)
        assertTrue(systemSoundRings)
    }

    /** The headphones it rang in were unplugged or ran out. */
    @Test fun theSystemSoundTakesOverWhenTheHeadphonesAreGone() {
        playback.canPlay = true
        ring()
        waitFor("the music") { playback.asked }
        pass(seconds = 20)
        playback.pausedByTheSystem()
        pass(seconds = 2)
        assertTrue(systemSoundRings)
    }

    @Test fun theSystemSoundTakesOverDuringTheFadeIn() {
        playback.canPlay = true
        ring(fadeInSec = 60)
        waitFor("the music") { playback.asked }
        pass(seconds = 10)
        playback.breakOff()
        pass(seconds = 2)
        assertTrue(systemSoundRings)
    }

    @Test fun pausingTheMusicYourselfKeepsItQuiet() {
        playback.canPlay = true
        ring()
        waitFor("the music") { playback.asked }
        pass(seconds = 20)
        playback.pause()
        pass(seconds = 60)
        assertFalse(systemSoundRings)
    }

    /** P-3, P-5: only while it rings, and before the first note. */
    @Test fun theMusicIsAnAlarmUntilItIsDismissed() {
        playback.canPlay = true
        ring()
        waitFor("the music") { playback.asked }
        assertEquals(listOf("alarm on", "play"), playback.calls)
        pass(seconds = 20)
        service.withIntent(intent(AlarmService.ACTION_DISMISS)).startCommand(0, 2)
        pass(seconds = 2)
        assertEquals(listOf("alarm on", "play", "pause", "alarm off"), playback.calls)
    }

    /** P-19: the alarm's repeat-all stayed on for good. */
    @Test fun theUsersRepeatModeComesBackAfterTheAlarm() {
        playback.canPlay = true
        playback.repeat(RepeatMode.Off)
        ring()
        waitFor("the music") { playback.asked }
        assertEquals(RepeatMode.All, playback.player.value.repeat)
        pass(seconds = 20)
        service.withIntent(intent(AlarmService.ACTION_DISMISS)).startCommand(0, 2)
        pass(seconds = 2)
        assertEquals(RepeatMode.Off, playback.player.value.repeat)
        assertEquals("the alarm must not press the repeat button, which is remembered", 0, playback.repeatPresses)
    }

    private val shown get() = shadowOf(app.getSystemService(NotificationManager::class.java)).getNotification(AlarmNotifier.NOTIFICATION_ID)

    /** P-13: since Android 14 even an ongoing notification can be swiped away, and with it Dismiss. */
    @Test fun aNotificationThatIsSwipedAwayComesBackWhileItRings() {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        playback.canPlay = true
        ring()
        waitFor("the music") { playback.asked }
        val swiped = checkNotNull(shadowOf(service.get()).lastForegroundNotification.deleteIntent)
        app.getSystemService(NotificationManager::class.java).cancel(AlarmNotifier.NOTIFICATION_ID)
        swiped.send()
        waitFor("the notification") { shown != null }
        assertEquals(2, shown.actions.size)
        pass(seconds = 5)
        assertTrue(playback.isPlaying)
        // Too late: nothing rings any more.
        service.withIntent(intent(AlarmService.ACTION_DISMISS)).startCommand(0, 2)
        pass(seconds = 2)
        app.getSystemService(NotificationManager::class.java).cancel(AlarmNotifier.NOTIFICATION_ID)
        swiped.send()
        pass(seconds = 1)
        assertNull(shown)
    }

    private fun ringScreens() = generateSequence { shadowOf(app).nextStartedActivity }
        .count { it.component?.className == AlarmRingActivity::class.java.name }

    /** P-13: without the notification permission this is the only way to Snooze and Dismiss. */
    @Test fun openingTheAppWhileItRingsShowsTheAlarm() {
        ActivityScenario.launch(MainActivity::class.java).use {
            pass(seconds = 1)
            assertEquals(0, ringScreens())
        }
        ring(AlarmSource.DefaultSound)
        waitFor("the sound") { systemSoundRings }
        ActivityScenario.launch(MainActivity::class.java).use {
            pass(seconds = 1)
            assertEquals(1, ringScreens())
        }
    }

    @Test fun anAlarmThatStartsWhileTheAppIsOpenShowsToo() {
        ActivityScenario.launch(MainActivity::class.java).use {
            pass(seconds = 1)
            ring(AlarmSource.DefaultSound)
            pass(seconds = 1)
            assertEquals(1, ringScreens())
        }
    }

    @Test fun aServiceThatIsStoppedLeavesNoAlarmBehind() {
        playback.canPlay = true
        ring()
        waitFor("the music") { playback.asked }
        service.destroy()
        assertEquals("alarm off", playback.calls.last())
    }

    @Test fun theSystemSoundIsAnAlarm() {
        ring(AlarmSource.DefaultSound)
        waitFor("the sound") { systemSoundRings }
        assertEquals(
            AudioAttributes.USAGE_ALARM,
            shadowOf(systemSounds.last()).audioAttributes?.usage,
        )
        assertFalse(playback.asked)
    }

    @Test fun aBrokenAlarmSoundFallsBackToTheRingtone() {
        val gone = Uri.parse("file:///sdcard/gone.ogg")
        Settings.System.putString(app.contentResolver, Settings.System.ALARM_ALERT, gone.toString())
        ShadowMediaPlayer.addException(DataSource.toDataSource(app, gone), java.io.IOException("gone"))
        ShadowMediaPlayer.addException(DataSource.toDataSource(app, Settings.System.DEFAULT_ALARM_ALERT_URI), java.io.IOException("gone"))
        ShadowMediaPlayer.addMediaInfo(
            DataSource.toDataSource(app, Settings.System.DEFAULT_RINGTONE_URI), ShadowMediaPlayer.MediaInfo(60_000, 0),
        )
        ring(AlarmSource.DefaultSound)
        waitFor("the ringtone") { systemSoundRings }
    }

    /** A player with an old song loaded at 2:00. The clock is the test's own. */
    private class PlayerWithASong(private val old: Song) : PlaybackConnection by FakePlayback() {
        var canPlay = false
        var hangs = false
        var asked = false
        val calls = mutableListOf<String>()
        private var base = 120_000L
        private var since: Long? = null
        val isPlaying get() = player.value.isPlaying

        override val player = MutableStateFlow(
            PlayerUiState(isConnected = true, currentSong = old, currentEntryUid = 10, repeat = RepeatMode.All),
        )
        override val queue = MutableStateFlow(QueueUiState(items = listOf(QueueItemUi(10, old)), currentIndex = 0))

        var repeatPresses = 0
        fun repeat(mode: RepeatMode) = player.update { it.copy(repeat = mode) }
        override fun cycleRepeat() { repeatPresses++; repeat(RepeatMode.entries[(player.value.repeat.ordinal + 1) % 3]) }
        override fun setRepeatForNow(mode: RepeatMode) = repeat(mode)

        fun start() {
            since = android.os.SystemClock.uptimeMillis()
            player.update { it.copy(isPlaying = true, playWhenReady = true) }
        }

        private fun hold() {
            base = currentPositionMs()
            since = null
            player.update { it.copy(isPlaying = false, playWhenReady = false) }
        }

        fun breakOff() { hold(); player.update { it.copy(hasError = true) } }
        fun pausedByTheSystem() { hold(); player.update { it.copy(systemPauseId = it.systemPauseId + 1) } }

        override fun playSong(song: Song, list: List<Song>, playlistId: String?) {
            asked = true
            calls += "play"
            // The tapped song shows at once, whether it can play or not.
            player.update { it.copy(currentSong = song, isPlaying = true) }
            if (!canPlay) return
            queue.value = QueueUiState(items = listOf(QueueItemUi(11, song)), currentIndex = 0)
            player.update { it.copy(currentEntryUid = 11) }
            base = 0
            start()
        }

        override fun pause() { calls += "pause"; hold() }
        override fun setAlarmSound(enabled: Boolean) { calls += if (enabled) "alarm on" else "alarm off" }
        override fun currentPositionMs(): Long =
            if (hangs) 5_000 else base + (since?.let { android.os.SystemClock.uptimeMillis() - it } ?: 0)
    }
}
