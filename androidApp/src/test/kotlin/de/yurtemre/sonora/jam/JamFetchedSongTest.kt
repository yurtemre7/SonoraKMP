package de.yurtemre.sonora.jam

import de.yurtemre.sonora.shared.jam.JamFetchChunk
import de.yurtemre.sonora.shared.jam.JamStateFrame
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

/** A song fetched from the host is not in the library, so the player needs another way to find it. */
@OptIn(ExperimentalCoroutinesApi::class)
class JamFetchedSongTest : JamControllerTestBase() {
    private fun TestScope.deliverFetched(jam: JamController, link: FakeLink) {
        link.deliver(JamStateFrame(state(missing).copy(allowGuestFetch = true)))
        runCurrent()
        jam.requestFetch(missing.jam())
        link.deliver(JamFetchChunk(missing.jam(), 0, 1, "opus", Base64.getEncoder().encodeToString(byteArrayOf(1, 2, 3))))
        runCurrent()
    }

    @Test fun thePlayerCanLookUpTheSongItIsToldToPlay() = runTest {
        val jam = controller()
        deliverFetched(jam, joined(jam))
        val id = playback.mirrorLoads.last().songIds.single()
        assertEquals("Missing", fetchedSongs[id]?.title)
        assertEquals("/cache/0.opus", fetchedSongs[id]?.filePath)
    }

    @Test fun leavingForgetsItAndTheNextJamUsesANewId() = runTest {
        val jam = controller()
        deliverFetched(jam, joined(jam))
        val first = playback.mirrorLoads.last().songIds.single()
        jam.leave()
        runCurrent()
        assertTrue(fetchedSongs.songs.value.isEmpty())

        deliverFetched(jam, joined(jam))
        assertNotEquals("the player still caches the first Jam's song", first, playback.mirrorLoads.last().songIds.single())
    }
}
