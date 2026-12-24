package de.yurtemre.sonora.jam

import de.yurtemre.sonora.shared.jam.JamStateFrame
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.testing.testSong
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertTrue
import org.junit.Test

/** A host's queue can be its whole library, and a guest may have none of it: finding that out must stay cheap. */
@OptIn(ExperimentalCoroutinesApi::class)
class JamLongQueueTest : JamControllerTestBase() {
    /** Counts how often the library is read from start to end. */
    private class CountingList(private val songs: List<Song>) : List<Song> by songs {
        var reads = 0
        override fun iterator(): Iterator<Song> { reads++; return songs.iterator() }
    }

    @Test fun aQueueTheGuestLacksDoesNotReadTheLibraryOncePerSong() = runTest {
        val library = CountingList(listOf(a, b, c))
        val link = joined(controller(library))
        val queue = (100L until 400L).map { testSong(it, "Missing $it") }.toTypedArray()
        repeat(3) {
            link.deliver(JamStateFrame(state(*queue, index = it)))
            runCurrent()
            advanceTimeBy(30_000)
        }
        assertTrue("the library was read ${library.reads} times", library.reads <= 1)
    }
}
