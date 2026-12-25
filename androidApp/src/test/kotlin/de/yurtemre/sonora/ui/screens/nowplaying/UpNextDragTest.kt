package de.yurtemre.sonora.ui.screens.nowplaying

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ApplicationProvider
import de.yurtemre.sonora.R
import de.yurtemre.sonora.playback.api.PlaybackConnection
import de.yurtemre.sonora.playback.api.QueueItemUi
import de.yurtemre.sonora.playback.api.QueueUiState
import de.yurtemre.sonora.testing.FakePlayback
import de.yurtemre.sonora.testing.startTestKoin
import de.yurtemre.sonora.testing.testSong
import de.yurtemre.sonora.ui.theme.SonoraTheme
import kotlin.random.Random
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.stopKoin
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Dragging a song in Up next: the queue is edited once, when the song is let go, and at the place it was let go. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w411dp-h891dp-xhdpi")
class UpNextDragTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val items = (1L..8L).map { QueueItemUi(it, testSong(it, "Song $it")) }
    private val moves = mutableListOf<Pair<Long, Long?>>()
    private val base = FakePlayback(current = items[0].song).apply { queue.value = QueueUiState(items, 0) }

    /** Set while the service is busy: moves wait here before they show in the queue. */
    private var waiting: MutableList<() -> Unit>? = null

    /** Moves reach the queue at once, unless [waiting]. */
    private val playback = object : PlaybackConnection by base {
        override fun moveQueueItem(entryUid: Long, aboveUid: Long?) {
            moves += entryUid to aboveUid
            waiting?.add { apply(entryUid, aboveUid) } ?: apply(entryUid, aboveUid)
        }

        private fun apply(uid: Long, above: Long?) {
            val q = base.queue.value
            val moved = q.items.first { it.entryUid == uid }
            val rest = q.items - moved
            base.queue.value = q.copy(items = rest.toMutableList().apply { add(rest.indexOfFirst { it.entryUid == above } + 1, moved) })
        }
    }
    private var open by mutableStateOf(true)

    @After fun tearDown() = stopKoin()

    private fun show() {
        startTestKoin(app, songs = items.map { it.song }, playback = playback)
        compose.setContent { SonoraTheme { if (open) UpNextView(SnackbarHostState(), onOpenAlbum = {}, onOpenArtist = {}) } }
        compose.waitForIdle()
    }

    private fun list(): SemanticsNodeInteraction = compose.onNode(hasScrollToIndexAction())

    private fun queued(): List<Long> = base.queue.value.items.map { it.entryUid }

    /** The songs on screen, top to bottom. */
    private fun shown(): List<Long> = compose.onAllNodes(hasContentDescription("Song ", substring = true)).fetchSemanticsNodes()
        .sortedBy { it.positionInRoot.y }
        .map { n -> n.config.getOrNull(SemanticsProperties.ContentDescription)!!.first().substringAfter("Song ").takeWhile(Char::isDigit).toLong() }

    /** Presses the drag handle of [song]. */
    private fun lift(song: Int) {
        val row = shown().indexOf(song.toLong())
        val handles = compose.onAllNodes(hasContentDescription(app.getString(R.string.up_next_drag_handle))).fetchSemanticsNodes()
            .map { it.boundsInRoot }.sortedBy { it.top }
        rowHeight = handles[1].top - handles[0].top
        val origin = list().fetchSemanticsNode().boundsInRoot.topLeft
        list().performTouchInput { down(handles[row].center - origin) }
        compose.waitForIdle()
    }

    private var rowHeight = 0f

    /** Drags on by [rows] rows (up when negative), slowly enough for every row to give way. */
    private fun drag(rows: Int) = repeat(kotlin.math.abs(rows) * 5) {
        list().performTouchInput { moveBy(Offset(0f, if (rows < 0) -rowHeight / 5 else rowHeight / 5), delayMillis = 32) }
        compose.waitForIdle()
    }

    private fun drop() {
        list().performTouchInput { up() }
        compose.waitForIdle()
    }

    @Test fun oneDragIsOneMove() {
        show()
        lift(3); drag(3); drop()
        assertEquals(listOf(1L, 2, 4, 5, 6, 3, 7, 8), queued())
        assertEquals(queued(), shown())
        assertEquals(listOf(3L to 6L), moves)
    }

    @Test fun upwardsToo() {
        show()
        lift(6); drag(-3); drop()
        assertEquals(listOf(1L, 2, 6, 3, 4, 5, 7, 8), queued())
        assertEquals(listOf(6L to 2L), moves)
    }

    @Test fun aSongPutBackWhereItWasMovesNothing() {
        show()
        lift(3); drag(2); drag(-2); drop()
        assertEquals(items.map { it.entryUid }, queued())
        assertEquals(queued(), shown())
        assertEquals(emptyList<Pair<Long, Long?>>(), moves)
    }

    @Test fun theQueueStaysAsItIsUntilTheSongIsLetGo() {
        show()
        lift(3); drag(3)
        assertEquals(emptyList<Pair<Long, Long?>>(), moves)
        assertEquals(listOf(1L, 2, 4, 5, 6, 3, 7, 8), shown())
        drop()
    }

    @Test fun aSecondDragBeforeTheFirstOneShowsInTheQueue() {
        val late = mutableListOf<() -> Unit>()
        waiting = late
        show()
        lift(3); drag(3); drop()
        assertEquals(listOf(1L, 2, 4, 5, 6, 3, 7, 8), shown())
        lift(4); drag(1); drop()
        assertEquals(listOf(1L, 2, 5, 4, 6, 3, 7, 8), shown())
        assertEquals(items.map { it.entryUid }, queued())
        late.forEach { it() }
        compose.waitForIdle()
        assertEquals(listOf(1L, 2, 5, 4, 6, 3, 7, 8), queued())
        assertEquals(queued(), shown())
    }

    @Test fun aSongDraggedBackBeforeTheFirstDragShowsInTheQueue() {
        val late = mutableListOf<() -> Unit>()
        waiting = late
        show()
        lift(3); drag(3); drop()
        lift(3); drag(-3); drop()
        late.forEach { it() }
        compose.waitForIdle()
        assertEquals(items.map { it.entryUid }, queued())
        assertEquals(queued(), shown())
    }

    @Test fun theSongThatPlaysEndsMeanwhile() {
        show()
        lift(4); drag(1)
        base.queue.value = base.queue.value.copy(currentIndex = 2)
        compose.waitForIdle()
        drag(1); drop()
        assertEquals(listOf(1L, 2, 3, 5, 6, 4, 7, 8), queued())
        assertEquals(1, moves.size)
        // Only now the played songs leave the list: one is kept above the song that plays.
        assertEquals(listOf(2L, 3, 5, 6, 4, 7, 8), shown())
    }

    @Test fun anotherSongIsRemovedMeanwhile() {
        show()
        lift(4); drag(1)
        base.queue.value = QueueUiState(items.filterNot { it.entryUid == 2L }, 0)
        compose.waitForIdle()
        drag(1); drop()
        assertEquals(listOf(1L, 3, 5, 6, 4, 7, 8), queued())
        assertEquals(queued(), shown())
    }

    @Test fun songsAreAddedMeanwhile() {
        show()
        lift(3); drag(1)
        val added = QueueItemUi(20, testSong(20, "Song 20"))
        base.queue.value = QueueUiState(items.take(1) + added + items.drop(1), 0)
        compose.waitForIdle()
        drag(1); drop()
        assertEquals(listOf(1L, 20, 2, 4, 5, 3, 6, 7, 8), queued())
        assertEquals(queued(), shown())
    }

    @Test fun theDraggedSongItselfIsRemovedMeanwhile() {
        show()
        lift(4); drag(1)
        moves.clear()
        base.queue.value = QueueUiState(items.filterNot { it.entryUid == 4L }, 0)
        compose.waitForIdle()
        drag(1); drop()
        assertEquals(listOf(1L, 2, 3, 5, 6, 7, 8), queued())
        assertEquals(queued(), shown())
        assertEquals(emptyList<Pair<Long, Long?>>(), moves)
    }

    @Test fun anotherQueueIsLoadedMeanwhile() {
        show()
        lift(4); drag(1)
        moves.clear()
        base.queue.value = QueueUiState((31L..33L).map { QueueItemUi(it, testSong(it, "Song $it")) }, 0)
        compose.waitForIdle()
        drop()
        assertEquals(listOf(31L, 32, 33), queued())
        assertEquals(queued(), shown())
        assertEquals(emptyList<Pair<Long, Long?>>(), moves)
    }

    @Test fun aGestureTheSystemTakesAwayKeepsWhatIsShown() {
        show()
        lift(3); drag(2)
        list().performTouchInput { cancel() }
        compose.waitForIdle()
        assertEquals(listOf(1L, 2, 4, 5, 3, 6, 7, 8), queued())
        assertEquals(1, moves.size)
    }

    @Test fun closingTheListDuringADragKeepsWhatWasShown() {
        show()
        lift(3); drag(2)
        open = false
        compose.waitForIdle()
        assertEquals(listOf(1L, 2, 4, 5, 3, 6, 7, 8), queued())
        assertEquals(1, moves.size)
    }

    @Test fun theOneMoveEndsWhereTheStepsWouldHave() = repeat(500) { seed ->
        val r = Random(seed)
        val queue = (0L until r.nextLong(1, 30)).shuffled(r)
        val moved = queue.random(r)
        var steps = queue
        repeat(r.nextInt(10)) { steps = steps.moved(steps.indexOf(moved) to r.nextInt(queue.size)) }
        assertEquals("seed $seed", steps, queueMove(queue, steps, moved)?.let { queue.moved(it) } ?: queue)
        assertNull(queueMove(queue, steps - moved, moved))
        assertNull(queueMove(queue - moved, steps, moved))
    }

    private fun List<Long>.moved(move: Pair<Int, Int>) = toMutableList().apply { add(move.second, removeAt(move.first)) }
}
