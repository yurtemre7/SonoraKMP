package de.yurtemre.sonora.playback

import androidx.annotation.OptIn as AndroidOptIn
import androidx.media3.common.C
import androidx.media3.common.FlagSet
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.core.app.ApplicationProvider
import de.yurtemre.sonora.shared.audio.TransitionFade
import kotlin.math.abs
import kotlin.random.Random
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** "Fade between songs" follows the song without waking the phone while the volume does not change. */
@OptIn(ExperimentalCoroutinesApi::class)
@AndroidOptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class TransitionFaderTest {
    private val exo: ExoPlayer = PlayerFactory.create(ApplicationProvider.getApplicationContext())
    private val scope = TestScope(StandardTestDispatcher())
    private val player = Clocked()
    private val volumes = VolumeComposer(player)
    private val fader = TransitionFader(player, volumes, scope)

    @After fun tearDown() { fader.stop(); exo.release() }

    /** A player whose position runs with the virtual clock, and that reports changes the way ExoPlayer does. */
    private inner class Clocked : ForwardingPlayer(exo) {
        private val listeners = mutableListOf<Player.Listener>()
        private var playing = false
        private var followed = true
        private var repeat = Player.REPEAT_MODE_OFF
        private var params = PlaybackParameters.DEFAULT
        private var length = SONG_MS
        private var anchorMs = 0L
        private var anchorAt = 0L
        /** The moments at which the fader looked at the song: its wake-ups. */
        val looks = mutableSetOf<Long>()

        /** The main thread hangs this long right after the next look. */
        var stallMs = 0L

        private val now get() = scope.testScheduler.currentTime
        fun at() = (anchorMs + if (playing) ((now - anchorAt) * params.speed).toLong() else 0L)
            .let { if (length > 0) it.coerceAtMost(length) else it }

        override fun isPlaying() = playing
        override fun getCurrentPosition() = at().also { looks += now; anchorMs += stallMs; stallMs = 0 }
        override fun getDuration() = length
        override fun hasNextMediaItem() = followed
        override fun getRepeatMode() = repeat
        override fun getPlaybackParameters() = params
        override fun addListener(listener: Player.Listener) { listeners += listener }
        override fun removeListener(listener: Player.Listener) { listeners -= listener }
        // ExoPlayer reports a volume change too: the fader's own steps must not wake it again.
        override fun setVolume(volume: Float) = emit(Player.EVENT_VOLUME_CHANGED)

        private fun anchor(positionMs: Long = at()) { anchorMs = positionMs; anchorAt = now }

        private fun emit(vararg events: Int) {
            val set = Player.Events(FlagSet.Builder().addAll(*events).build())
            listeners.toList().forEach { it.onEvents(this, set) }
        }

        fun setPlaying(value: Boolean) {
            if (value == playing) return
            anchor(); playing = value
            listeners.toList().forEach { it.onIsPlayingChanged(value) }
            emit(Player.EVENT_IS_PLAYING_CHANGED)
        }
        fun jump(positionMs: Long) { anchor(positionMs); emit(Player.EVENT_POSITION_DISCONTINUITY) }
        fun speed(value: Float) { anchor(); params = PlaybackParameters(value); emit(Player.EVENT_PLAYBACK_PARAMETERS_CHANGED) }
        fun follow(value: Boolean) { followed = value; emit(Player.EVENT_TIMELINE_CHANGED) }
        fun repeatMode(value: Int) { repeat = value; emit(Player.EVENT_REPEAT_MODE_CHANGED) }
        fun length(ms: Long) { length = ms; emit(Player.EVENT_TIMELINE_CHANGED) }
        fun nextSong(ms: Long) {
            length = ms; anchor(0)
            emit(Player.EVENT_MEDIA_ITEM_TRANSITION, Player.EVENT_POSITION_DISCONTINUITY)
        }
        fun expected(fadeMs: Long) = TransitionFade.gain(at(), length, fadeMs, followed || repeat != Player.REPEAT_MODE_OFF)
    }

    /**
     * Runs for [ms]. The volume may lag by one 100 ms step: never further off than the song moves in that time, and
     * after a change (every run starts with one) not looked at before it is over. Nothing is heard while paused.
     */
    private fun run(ms: Long, fadeSeconds: Int = FADE_S, tell: () -> String = { "" }) {
        scope.runCurrent()
        repeat((ms / 10).toInt()) {
            scope.advanceTimeBy(10); scope.runCurrent()
            if (it < 10 || !player.isPlaying) return@repeat
            val fadeMs = fadeSeconds * 1000L
            val step = 120.0 * player.playbackParameters.speed / 1000 // the shortest fade here is 1.5 s long
            val expected = player.expected(fadeMs)
            assertTrue(
                "at ${player.at()}: ${volumes.transition}, expected $expected ${tell()}",
                abs(expected - volumes.transition) <= step,
            )
        }
    }

    private fun start(fadeSeconds: Int = FADE_S) { fader.setFadeSeconds(fadeSeconds); player.setPlaying(true) }

    @Test fun aSongTakesFewWakeUps() {
        start()
        run(SONG_MS)
        assertTrue("${player.looks.size} wake-ups", player.looks.size < 130)
        assertEquals(0.0, volumes.transition, 0.03)
    }

    @Test fun aFadeThatEndsDuringAHangStillReachesFullVolume() {
        start(); run(3_850)
        player.stallMs = 500
        scope.advanceTimeBy(300); scope.runCurrent()
        assertEquals(1.0, volumes.transition, 0.0)
    }

    @Test fun aSeekIntoTheFade() { start(); run(20_000); player.jump(SONG_MS - 2_000); run(1_900) }

    @Test fun aSeekBackOutOfTheFade() { start(); player.jump(SONG_MS - 2_000); run(500); player.jump(60_000); run(1_000) }

    @Test fun aFasterSongFadesEarlier() { start(); run(10_000); player.jump(SONG_MS - 24_000); run(1_000); player.speed(3f); run(7_000) }

    @Test fun aSlowerSongFadesLater() { start(); player.jump(SONG_MS - 14_000); run(1_000); player.speed(0.5f); run(20_000) }

    @Test fun aPauseMovesTheFade() {
        start(); player.jump(SONG_MS - 10_000); run(3_000)
        player.setPlaying(false); run(60_000)
        player.setPlaying(true); run(6_900)
    }

    @Test fun aSongQueuedBehindTheLastOneBringsTheFadeBack() {
        player.follow(false); start(); player.jump(SONG_MS - 9_000); run(6_500)
        player.follow(true); run(2_400)
    }

    @Test fun noFadeOnceNothingFollows() { start(); player.jump(SONG_MS - 9_000); run(2_000); player.follow(false); run(6_900) }

    @Test fun repeatTurnedOnBringsTheFadeBack() {
        player.follow(false); start(); player.jump(SONG_MS - 9_000); run(6_500)
        player.repeatMode(Player.REPEAT_MODE_ALL); run(2_400)
    }

    @Test fun anotherFadeLengthCountsAtOnce() {
        start(); player.jump(SONG_MS - 15_000); run(4_000)
        fader.setFadeSeconds(12); run(10_900, fadeSeconds = 12)
    }

    @Test fun aLengthThatIsKnownLate() { player.length(C.TIME_UNSET); start(); run(5_000); player.length(8_000); run(2_900) }

    @Test fun theNextSongFadesInAndOut() { start(); player.jump(SONG_MS - 1_000); run(990); player.nextSong(12_000); run(11_900) }

    /** An overlapping crossfade borrows the volume and hands it back in the middle of the new song. */
    @Test fun afterAnOverlapTheFaderGoesOn() {
        start(); run(30_000)
        fader.suspended = true
        player.nextSong(20_000); volumes.transition = 1.0
        scope.advanceTimeBy(FADE_S * 1000L); scope.runCurrent()
        assertEquals(1.0, volumes.transition, 0.0)
        fader.suspended = false
        run(15_900)
    }

    @Test fun whateverHappensTheVolumeFollowsTheSong() = repeat(60) { seed ->
        val r = Random(seed)
        val log = mutableListOf<String>()
        fun op(name: String, block: () -> Unit) { log += "$name@${player.at()}"; block() }
        var fade = FADE_S
        player.length(SONG_MS); player.follow(true); player.speed(1f); player.jump(0)
        start(fade)
        repeat(25) {
            when (r.nextInt(9)) {
                0 -> op("jump") { player.jump(r.nextLong(SONG_MS)) }
                1 -> op("near end") { player.jump(SONG_MS - r.nextLong(15_000)) }
                2 -> op("speed") { player.speed(r.nextInt(5, 31) / 10f) }
                3 -> op("play or pause") { player.setPlaying(!player.isPlaying) }
                4 -> op("follow") { player.follow(r.nextBoolean()) }
                5 -> op("repeat") { player.repeatMode(r.nextInt(3)) }
                6 -> op("length") { player.length(listOf(C.TIME_UNSET, 3_000L, 30_000L, SONG_MS).random(r)) }
                7 -> op("next") { player.nextSong(listOf(5_000L, 20_000L, SONG_MS).random(r)) }
                else -> op("fade") { fade = listOf(2, 4, 8, 12).random(r); fader.setFadeSeconds(fade) }
            }
            run(r.nextLong(100, 6_000), fade) { "seed $seed, $log" }
        }
        player.setPlaying(false); scope.runCurrent()
    }

    private companion object {
        const val SONG_MS = 240_000L
        const val FADE_S = 4
    }
}
