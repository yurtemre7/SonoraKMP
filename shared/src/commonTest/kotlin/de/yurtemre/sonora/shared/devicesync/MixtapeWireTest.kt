package de.yurtemre.sonora.shared.devicesync

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MixtapeWireTest {
    private fun song(path: String, size: Long = 1000, title: String = "T") = MixtapeSong(path, size, title, "A", 1000)

    private fun build(vararg songs: MixtapeSong, root: String? = "/music") = MixtapeWire.build(
        protocol = 1,
        playlistName = "Mix",
        sleeve = MixtapeSleeve("Side A", "Hi", "Mia"),
        songs = songs.toList(),
        deviceId = "d",
        deviceName = "Phone",
        commonRoot = root,
    )

    @Test fun buildKeepsPlaylistOrderAndRelativePaths() {
        val o = assertNotNull(build(song("/music/B/two.flac"), song("/music/A/one.mp3")))
        assertEquals(listOf("B/two.flac", "A/one.mp3"), o.manifest.mixtape!!.tracks.map { it.relPath })
        assertEquals(mapOf(0 to "/music/B/two.flac", 1 to "/music/A/one.mp3"), o.absPathById)
        assertEquals(listOf(0, 1), o.manifest.files.map { it.id })
        assertTrue(MixtapeWire.isConsistent(o.manifest))
        assertEquals(0, o.manifest.bundle.backupJson.length)
    }

    @Test fun buildSkipsNonAudioEmptyAndDuplicateSongs() {
        val o = assertNotNull(
            build(song("/music/a.mp3"), song("/music/a.mp3"), song("/music/b.txt"), song("/music/c.mp3", size = 0), song("/music/d.ogg")),
        )
        assertEquals(listOf("a.mp3", "d.ogg"), o.manifest.mixtape!!.tracks.map { it.relPath })
    }

    @Test fun buildFallsBackToSafeNamesOutsideTheRootOrWithUnsafeNames() {
        val o = assertNotNull(build(song("/other/x.mp3"), song("/music/we:ird/y.mp3")))
        assertEquals(listOf("track-1.mp3", "track-2.mp3"), o.manifest.mixtape!!.tracks.map { it.relPath })
        assertTrue(o.manifest.mixtape!!.tracks.all { SyncPaths.sanitize(it.relPath) == it.relPath })
    }

    @Test fun buildKeepsSameNamesInDifferentCasesApart() {
        val o = assertNotNull(build(song("/music/A.mp3"), song("/music/a.mp3")))
        val rels = o.manifest.mixtape!!.tracks.map { it.relPath.lowercase() }
        assertEquals(rels.distinct(), rels)
    }

    @Test fun buildReturnsNullWhenNothingToSend() {
        assertNull(build(song("/music/a.txt")))
        assertNull(build())
    }

    @Test fun buildStripsControlCharactersFromTitles() {
        val o = assertNotNull(build(song("/music/a.mp3", title = "Bad\u0000Title")))
        assertEquals("BadTitle", o.manifest.mixtape!!.tracks.single().title)
    }

    @Test fun isConsistentRejectsExtraOrChangedFiles() {
        val m = assertNotNull(build(song("/music/a.mp3"), song("/music/b.mp3"))).manifest
        assertTrue(MixtapeWire.isConsistent(m))
        val extra = m.files + ManifestFile(2, "secret.mp3", 5, 0, FileKind.Audio)
        assertFalse(MixtapeWire.isConsistent(m.copy(files = extra)))
        assertFalse(MixtapeWire.isConsistent(m.copy(files = m.files.take(1))))
        assertFalse(MixtapeWire.isConsistent(m.copy(files = m.files.map { it.copy(relPath = "../x.mp3") })))
        assertFalse(MixtapeWire.isConsistent(m.copy(mixtape = null)))
    }

    @Test fun mixtapeFieldsSurviveTheManifestCodecAndOldPeersAreUnaffected() {
        val m = assertNotNull(build(song("/music/a.mp3"))).manifest
        assertEquals(m, FrameCodec.decodeManifest(FrameCodec.encodeManifest(m)))
        val plain = m.copy(mixtape = null)
        assertNull(FrameCodec.decodeManifest(FrameCodec.encodeManifest(plain)).mixtape)
        // A HELLO from an older app has no mixtape key.
        val old = FrameCodec.decodeBody(1, """{"protocol":1,"deviceId":"x","deviceName":"y"}""".encodeToByteArray())
        assertFalse((old as Frame.Hello).value.mixtape)
        val hello = Frame.Hello(Hello(1, "x", "y", mixtape = true))
        val bytes = FrameCodec.encode(hello)
        assertEquals(hello, FrameCodec.decodeBody(1, bytes.copyOfRange(FrameCodec.HEADER_SIZE, bytes.size)))
    }
}
