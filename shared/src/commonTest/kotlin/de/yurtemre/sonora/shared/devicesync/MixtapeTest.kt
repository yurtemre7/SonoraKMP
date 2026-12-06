package de.yurtemre.sonora.shared.devicesync

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertTrue

class MixtapeTest {
    private fun track(p: String, size: Long = 1000) = MixtapeTrack(p, size, "T", "A", 1000)
    private fun mt(vararg t: MixtapeTrack, name: String = "Road trip") = MixtapeManifest(playlistName = name, tracks = t.toList())
    private fun err(m: MixtapeManifest) = (MixtapeValidator.validate(m) as MixtapeResult.Invalid).error

    @Test fun validManifestKeepsOrderAndTrims() {
        val r = MixtapeValidator.validate(
            MixtapeManifest(
                playlistName = "  Mix ",
                sleeve = MixtapeSleeve(" T ", " n ", " Me "),
                tracks = listOf(track("b/2.mp3"), track("a/1.flac")),
            ),
        )
        val m = assertIs<MixtapeResult.Valid>(r).manifest
        assertEquals("Mix", m.playlistName)
        assertEquals(MixtapeSleeve("T", "n", "Me"), m.sleeve)
        assertEquals(listOf("b/2.mp3", "a/1.flac"), m.tracks.map { it.relPath })
    }

    @Test fun rejectsPathTraversal() {
        listOf("../evil.mp3", "a/../../evil.mp3", "/etc/x.mp3", "C:\\x.mp3", "..\\x.mp3", "a//b.mp3", "")
            .forEach { assertEquals(MixtapeError.UnsafePath, err(mt(track(it))), it) }
    }

    @Test fun rejectsNonAudio() {
        assertEquals(MixtapeError.NotAudio, err(mt(track("run.sh"))))
        assertEquals(MixtapeError.NotAudio, err(mt(track("a/cover.jpg"))))
        assertEquals(MixtapeError.NotAudio, err(mt(track("a/x.apk"))))
    }

    @Test fun rejectsBadStructure() {
        assertEquals(MixtapeError.NoTracks, err(mt()))
        assertEquals(MixtapeError.EmptyName, err(mt(track("a.mp3"), name = "  ")))
        assertEquals(MixtapeError.BadSize, err(mt(track("a.mp3", 0))))
        assertEquals(MixtapeError.BadSize, err(mt(track("a.mp3", -5))))
        assertEquals(MixtapeError.DuplicateFile, err(mt(track("a.mp3"), track("A.MP3"))))
        assertEquals(
            MixtapeError.UnsupportedVersion,
            err(MixtapeManifest(version = 2, playlistName = "x", tracks = listOf(track("a.mp3")))),
        )
        assertEquals(MixtapeError.TextTooLong, err(mt(track("a.mp3"), name = "x".repeat(101))))
        assertEquals(MixtapeError.ControlCharacters, err(mt(track("a.mp3"), name = "a\u0000b")))
    }

    @Test fun limitsTrackCountAndTotalSize() {
        val many = List(MixtapeLimits.MAX_TRACKS + 1) { track("f$it.mp3") }
        assertEquals(MixtapeError.TooManyTracks, err(MixtapeManifest(playlistName = "x", tracks = many)))
        val big = List(20) { track("f$it.mp3", MixtapeLimits.MAX_FILE_BYTES) }
        assertEquals(MixtapeError.TotalTooLarge, err(MixtapeManifest(playlistName = "x", tracks = big)))
        assertEquals(MixtapeError.BadSize, err(mt(track("a.mp3", Long.MAX_VALUE))))
    }

    @Test fun noteMayHaveNewlinesButNotOtherControls() {
        val ok = MixtapeManifest(playlistName = "x", sleeve = MixtapeSleeve(note = "a\nb"), tracks = listOf(track("a.mp3")))
        assertIs<MixtapeResult.Valid>(MixtapeValidator.validate(ok))
        val bad = ok.copy(sleeve = MixtapeSleeve(note = "a\u0007b"))
        assertEquals(MixtapeError.ControlCharacters, err(bad))
    }

    @Test fun parseRoundTripAndGarbage() {
        val m = mt(track("a/1.mp3", 2_000_001))
        val parsed = assertIs<MixtapeResult.Valid>(MixtapeValidator.parse(MixtapeValidator.encode(m)))
        assertEquals(m, parsed.manifest)
        assertEquals(MixtapeError.Malformed, (MixtapeValidator.parse("not json") as MixtapeResult.Invalid).error)
        assertEquals(MixtapeError.Malformed, (MixtapeValidator.parse("{}") as MixtapeResult.Invalid).error)
        val huge = "x".repeat(MixtapeLimits.MAX_MANIFEST_JSON_BYTES + 1)
        assertEquals(MixtapeError.TooLarge, (MixtapeValidator.parse(huge) as MixtapeResult.Invalid).error)
    }

    @Test fun summaryCountsAndRoundsUp() {
        val s = MixtapeValidator.summarize(mt(track("a.mp3", 1_500_000), track("b.mp3", 1)))
        assertEquals(2, s.songCount)
        assertEquals(1_500_001, s.totalBytes)
        assertEquals(2, s.megabytes)
        assertEquals(0, MixtapeSummary(0, 0).megabytes)
    }

    @Test fun planWritesOnlyBelowMixtapesFolderUsingFileNames() {
        val m = mt(track("Artist/Album/01 One.mp3"), track("x/y/z/02 Two.flac"))
        val p = MixtapePlanner.plan(m, emptySet(), emptySet())
        assertEquals(listOf("Mixtapes/Road trip/01 One.mp3", "Mixtapes/Road trip/02 Two.flac"), p.destPaths)
        p.destPaths.forEach { assertTrue(SyncPaths.sanitize(it) == it && it.startsWith("Mixtapes/")) }
    }

    @Test fun planNeverOverwritesAndRenamesCollisions() {
        val m = mt(track("a/Song.mp3"), track("b/Song.mp3"))
        val p = MixtapePlanner.plan(m, setOf("mixtapes/road trip/song.mp3"), emptySet())
        assertEquals(listOf("Mixtapes/Road trip/Song (2).mp3", "Mixtapes/Road trip/Song (3).mp3"), p.destPaths)
    }

    @Test fun planKeepsExistingPlaylistsByRenaming() {
        val p = MixtapePlanner.plan(mt(track("a.mp3")), emptySet(), setOf("road trip", "Road trip (2)"))
        assertEquals("Road trip (3)", p.playlistName)
        assertEquals("Road trip", MixtapePlanner.plan(mt(track("a.mp3")), emptySet(), emptySet()).playlistName)
    }

    @Test fun folderNameIsAlwaysSafe() {
        assertEquals("Mixtape", MixtapePlanner.folderName(".."))
        assertEquals("Mixtape", MixtapePlanner.folderName("   "))
        assertEquals("a_b_c", MixtapePlanner.folderName("a/b\\c"))
        listOf("../../etc", "..", "a/../b", "C:\\x", "\u0000x", "../").forEach {
            val f = MixtapePlanner.folderName(it)
            assertTrue('/' !in f && '\\' !in f && f != ".." && f != "." && f.isNotEmpty(), f)
        }
    }

    @Test fun maliciousPlaylistNameCannotEscape() {
        val p = MixtapePlanner.plan(mt(track("a.mp3"), name = "../../outside"), emptySet(), emptySet())
        assertTrue(p.destPaths.all { SyncPaths.sanitize(it) == it && it.startsWith("Mixtapes/") })
    }

    @Test fun planRejectsUnvalidatedManifest() {
        assertFailsWith<IllegalArgumentException> { MixtapePlanner.plan(mt(track("../x.mp3")), emptySet(), emptySet()) }
    }
}
