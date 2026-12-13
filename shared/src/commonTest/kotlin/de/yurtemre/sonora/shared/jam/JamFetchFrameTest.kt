package de.yurtemre.sonora.shared.jam

import de.yurtemre.sonora.shared.devicesync.DeviceSyncProtocolException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class JamFetchFrameTest {
    private val song = JamSong("Midnight City", "M83", "Hurry Up, We're Dreaming", 243_000L)

    @Test
    fun roundTripFetchRequestChunkAndError() {
        val frames: List<JamFrame> = listOf(
            JamFetchRequest(song),
            JamFetchChunk(song, chunkIndex = 0, totalChunks = 2, extension = "mp3", dataBase64 = "SGVsbG8="),
            JamFetchError(song, "disabled"),
        )
        for (frame in frames) {
            val encoded = JamFrameCodec.encode(frame)
            val (type, length) = JamFrameCodec.decodeHeader(encoded)
            val payload = encoded.copyOfRange(JamFrameCodec.HEADER_SIZE, JamFrameCodec.HEADER_SIZE + length)
            assertEquals(frame, JamFrameCodec.decode(type, payload))
        }
    }

    @Test
    fun fetchChunkSanitizesExtensionAndValidatesBounds() {
        val dirty = JamFetchChunk(song, chunkIndex = 0, totalChunks = 1, extension = "../MP3!", dataBase64 = "AA==")
        val encoded = JamFrameCodec.encode(dirty)
        val (type, length) = JamFrameCodec.decodeHeader(encoded)
        val decoded = JamFrameCodec.decode(type, encoded.copyOfRange(JamFrameCodec.HEADER_SIZE, JamFrameCodec.HEADER_SIZE + length)) as JamFetchChunk
        assertEquals("mp3", decoded.extension)

        val badBounds = JamFetchChunk(song, chunkIndex = 2, totalChunks = 2, extension = "mp3", dataBase64 = "AA==")
        val badEncoded = JamFrameCodec.encode(badBounds)
        val (badType, badLen) = JamFrameCodec.decodeHeader(badEncoded)
        assertFailsWith<DeviceSyncProtocolException> {
            JamFrameCodec.decode(badType, badEncoded.copyOfRange(JamFrameCodec.HEADER_SIZE, JamFrameCodec.HEADER_SIZE + badLen))
        }
    }

    @Test
    fun hostSettingsPropagateAllowGuestFetchToState() {
        val initial = JamHostState.initial()
        assertFalse(initial.settings.allowGuestFetch)
        assertFalse(initial.state.allowGuestFetch)

        val enabled = initial.apply(JamEvent.HostAction(HostAction.SetSettings(JamSettings(allowGuestFetch = true))))
        assertTrue(enabled.settings.allowGuestFetch)
        assertTrue(enabled.state.allowGuestFetch)
    }
}
