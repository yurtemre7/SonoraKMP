package de.yurtemre.sonora.shared.jam

import de.yurtemre.sonora.shared.devicesync.DeviceSyncProtocolException
import de.yurtemre.sonora.shared.model.Song
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Common ground (D-97): normalization, salted hashes, the intersection and the additive wire pieces. */
class CommonGroundTest {
    private fun song(id: Long, title: String, artist: String) =
        Song(id = id, title = title, artist = artist, album = "", filePath = "/m/$id.mp3", durationMs = 180_000)

    private fun hex(bytes: ByteArray) = bytes.joinToString("") { (it.toInt() and 0xFF).toString(16).padStart(2, '0') }

    @Test fun sha256MatchesTheKnownVectors() {
        assertEquals("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855", hex(Sha256.digest(ByteArray(0))))
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            hex(Sha256.digest("abc".encodeToByteArray())),
        )
        // 56 bytes: the padding spills into a second block.
        assertEquals(
            "248d6a61d20638b8e5c026930c3e6039a33ce45964ff2167f6ecedd419db06c1",
            hex(Sha256.digest("abcdbcdecdefdefgefghfghighijhijkijkljklmklmnlmnomnopnopq".encodeToByteArray())),
        )
    }

    @Test fun normalizationIgnoresCasePunctuationAndSpacing() {
        val a = CommonGround.normalize("Don't Stop  Me Now!", "QUEEN")
        assertEquals(a, CommonGround.normalize("don't stop me now", "Queen"))
        assertEquals(a, CommonGround.normalize("  Don't   Stop Me Now ", " queen."))
        assertNotEquals(a, CommonGround.normalize("Don't Stop Me Now", "Queens"))
    }

    @Test fun normalizationIsStableAndKeepsTitleAndArtistApart() {
        assertEquals("don t stop\u001Fqueen", CommonGround.normalize("Don't Stop", "Queen"))
        assertEquals(CommonGround.normalize("A", "B"), CommonGround.normalize("A", "B"))
        // "ab" + "c" must not collide with "a" + "bc".
        assertNotEquals(CommonGround.normalize("ab", "c"), CommonGround.normalize("a", "bc"))
        assertEquals("\u001F", CommonGround.normalize("", ""))
    }

    @Test fun hashIsShortLowerHexAndStable() {
        val h = CommonGround.hash("salt", "Song", "Artist")
        assertEquals(CommonGround.HASH_LENGTH, h.length)
        assertTrue(h.all { it in "0123456789abcdef" })
        assertEquals(h, CommonGround.hash("salt", "Song", "Artist"))
        assertEquals(h, CommonGround.hash("salt", "SONG!", " artist"))
    }

    @Test fun differentSaltsGiveDifferentHashes() {
        assertNotEquals(CommonGround.hash("salt-1", "Song", "Artist"), CommonGround.hash("salt-2", "Song", "Artist"))
        assertNotEquals(CommonGround.hash("", "Song", "Artist"), CommonGround.hash("x", "Song", "Artist"))
    }

    @Test fun differentSongsGiveDifferentHashes() {
        assertNotEquals(CommonGround.hash("s", "One", "A"), CommonGround.hash("s", "Two", "A"))
        assertNotEquals(CommonGround.hash("s", "One", "A"), CommonGround.hash("s", "One", "B"))
    }

    @Test fun indexKeysSongsByHashAndKeepsTheLowestIdOfDuplicates() {
        val library = listOf(song(7, "Same", "Band"), song(3, "SAME!", "band"), song(5, "Other", "Band"))
        val index = CommonGround.index("s", library)
        assertEquals(2, index.size)
        assertEquals(3L, index.getValue(CommonGround.hash("s", "Same", "Band")).id)
        assertEquals(5L, index.getValue(CommonGround.hash("s", "Other", "Band")).id)
    }

    @Test fun twoPhonesWithDifferentTagSpellingStillMatch() {
        val mine = CommonGround.index("s", listOf(song(1, "Hello, World", "Some Band")))
        val theirs = CommonGround.index("s", listOf(song(40, "hello world", "SOME BAND"), song(41, "Unique", "Me")))
        assertEquals(mine.keys, mine.keys.intersect(theirs.keys))
    }

    @Test fun roomIntersectsTheHostAndEveryOptedInGuest() {
        val room = CommonGroundRoom("s", listOf("a", "b", "c", "d"))
        assertEquals(1, room.participants)
        assertEquals(emptySet(), room.common()) // no guest yet: nothing to compare with
        room.submit("g1", listOf("a", "b", "c", "x"))
        assertEquals(setOf("a", "b", "c"), room.common())
        room.submit("g2", listOf("b", "c", "d"))
        assertEquals(setOf("b", "c"), room.common())
        assertEquals(3, room.participants)
        assertEquals(listOf("g1", "g2"), room.guestIds)
    }

    @Test fun roomForgetsGuestsThatOptOutOrLeave() {
        val room = CommonGroundRoom("s", listOf("a", "b"))
        room.submit("g1", listOf("a"))
        room.submit("g2", listOf("b"))
        assertEquals(emptySet(), room.common())
        room.submit("g2", emptyList()) // opted out
        assertEquals(setOf("a"), room.common())
        room.remove("g1") // left
        assertEquals(emptySet(), room.common())
        assertEquals(1, room.participants)
    }

    @Test fun aGuestThatResendsReplacesItsEarlierList() {
        val room = CommonGroundRoom("s", listOf("a", "b"))
        room.submit("g", listOf("a"))
        room.submit("g", listOf("a", "b"))
        assertEquals(setOf("a", "b"), room.common())
        assertEquals(2, room.participants)
    }

    @Test fun saltValidation() {
        assertTrue(CommonGround.isValidSalt("0123456789abcdef"))
        assertTrue(!CommonGround.isValidSalt(null))
        assertTrue(!CommonGround.isValidSalt(" "))
        assertTrue(!CommonGround.isValidSalt("x".repeat(CommonGround.MAX_SALT_LENGTH + 1)))
    }

    // ---- wire ------------------------------------------------------------------------------------------------------

    private fun roundTrip(frame: JamFrame): JamFrame {
        val bytes = JamFrameCodec.encode(frame)
        val (type, len) = JamFrameCodec.decodeHeader(bytes.copyOfRange(0, JamFrameCodec.HEADER_SIZE))
        assertEquals(bytes.size - JamFrameCodec.HEADER_SIZE, len)
        return JamFrameCodec.decode(type, bytes.copyOfRange(JamFrameCodec.HEADER_SIZE, bytes.size))
    }

    @Test fun commonFramesRoundTrip() {
        val hashes = listOf("0123456789abcdef", "fedcba9876543210")
        assertEquals(JamCommonHashes(hashes), roundTrip(JamCommonHashes(hashes)))
        assertEquals(JamCommonHashes(emptyList()), roundTrip(JamCommonHashes(emptyList())))
        assertEquals(JamCommonResult(3, hashes), roundTrip(JamCommonResult(3, hashes)))
    }

    @Test fun badHashesAreAProtocolError() {
        assertFailsWith<DeviceSyncProtocolException> { roundTrip(JamCommonHashes(listOf("short"))) }
        assertFailsWith<DeviceSyncProtocolException> { roundTrip(JamCommonResult(2, listOf("x".repeat(40)))) }
    }

    @Test fun theSaltIsAnAdditiveFieldOfTheState() {
        val state = JamState(emptyList(), 0, false, 0, 0, true, false, commonSalt = "abc123")
        assertEquals("abc123", (roundTrip(JamStateFrame(state)) as JamStateFrame).state.commonSalt)
        // A state from a build that does not know the field decodes with no salt.
        val old = """{"queue":[],"index":0,"playing":false,"positionMs":0,"hostTimeMs":0,"guestsCanAdd":true,"guestsCanControl":false}"""
        val frame = JamFrameCodec.decode(2, old.encodeToByteArray()) as JamStateFrame
        assertNull(frame.state.commonSalt)
        // And a build that does not know it would ignore it: the codec ignores unknown keys the same way.
        val future = old.dropLast(1) + ""","commonSalt":"s","somethingNew":1}"""
        assertEquals("s", (JamFrameCodec.decode(2, future.encodeToByteArray()) as JamStateFrame).state.commonSalt)
    }

    @Test fun theHostOffersAndWithdrawsTheSaltWithoutTouchingTheRest() {
        var s = JamHostState.initial()
        s = s.apply(JamEvent.HostAction(HostAction.SetQueue(listOf(JamSong("T", "A", "B", 1)), 0)))
        val offered = s.apply(JamEvent.HostAction(HostAction.SetCommonSalt("salt")))
        assertEquals("salt", offered.state.commonSalt)
        assertEquals(s.state.queue, offered.state.queue)
        // The salt survives later host actions and goes away when withdrawn.
        assertEquals("salt", offered.apply(JamEvent.HostAction(HostAction.Play(0, 5))).state.commonSalt)
        assertNull(offered.apply(JamEvent.HostAction(HostAction.SetCommonSalt(null))).state.commonSalt)
        // A guest's hashes never change the state.
        assertEquals(offered, offered.apply(JamEvent.CommonHashes("g", listOf("0123456789abcdef"))))
    }
}
