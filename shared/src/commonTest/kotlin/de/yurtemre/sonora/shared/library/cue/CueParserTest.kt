package de.yurtemre.sonora.shared.library.cue

import kotlin.test.*

class CueParserTest {
    private val album = """
        REM GENRE "Progressive Rock"
        REM DATE 1973
        REM DISCID 8A0B0C0D
        REM COMMENT "ExactAudioCopy v1.0"
        REM REPLAYGAIN_ALBUM_GAIN -7.50 dB
        PERFORMER "Pink Floyd"
        TITLE "The Dark Side of the Moon"
        FILE "Pink Floyd - DSOTM.flac" WAVE
          TRACK 01 AUDIO
            TITLE "Speak to Me"
            PERFORMER "Pink Floyd"
            REM REPLAYGAIN_TRACK_GAIN -3.10 dB
            INDEX 01 00:00:00
          TRACK 02 AUDIO
            TITLE "Breathe"
            SONGWRITER "Waters"
            PREGAP 00:02:00
            INDEX 00 01:08:30
            INDEX 01 01:10:00
          TRACK 03 AUDIO
            TITLE "On the Run"
            INDEX 01 04:00:37
    """.trimIndent()

    @Test fun typicalAlbum() {
        val s = CueParser.parse(album)
        assertTrue(s.isSingleFile)
        assertEquals("Progressive Rock", s.rem["GENRE"])
        assertEquals("1973", s.rem["DATE"])
        assertEquals("8A0B0C0D", s.rem["DISCID"])
        assertEquals("ExactAudioCopy v1.0", s.rem["COMMENT"])
        assertEquals("-7.50 dB", s.rem["REPLAYGAIN_ALBUM_GAIN"])
        assertEquals("The Dark Side of the Moon", s.title)
        val f = s.files.single()
        assertEquals("Pink Floyd - DSOTM.flac", f.name)
        assertEquals(listOf(1, 2, 3), f.tracks.map { it.no })
        assertEquals("-3.10 dB", f.tracks[0].replayGainTrackGain)
        assertEquals("Waters", f.tracks[1].songwriter)
        assertEquals(68_400L, f.tracks[1].index00Ms) // 30 frames = 400 ms
        assertEquals(70_000L, f.tracks[1].index01Ms)
        assertNull(f.tracks[0].index00Ms)
    }

    @Test fun toTracksUsesIndex01AndTotalDuration() {
        val t = CueParser.parse(album).toTracks(600_000)
        assertEquals(3, t.size)
        assertEquals(0L, t[0].startMs)
        assertEquals(70_000L, t[0].endMs) // next INDEX 01, not INDEX 00
        assertEquals(70_000L, t[1].startMs)
        assertEquals(240_493L, t[1].endMs)
        assertEquals(240_493L, t[2].startMs)
        assertEquals(600_000L, t[2].endMs)
        assertEquals("Pink Floyd", t[1].performer) // inherited from sheet
    }

    @Test fun toTracksClampsToDuration() {
        val t = CueParser.parse(album).toTracks(100_000)
        assertEquals(2, t.size) // track 3 starts beyond the file
        assertEquals(100_000L, t[1].endMs)
    }

    @Test fun bomAndLineEndings() {
        val body = "FILE \"a.wav\" WAVE\nTRACK 01 AUDIO\nTITLE \"X\"\nINDEX 01 00:00:00\nTRACK 02 AUDIO\nINDEX 01 03:00:00\n"
        for (nl in listOf("\n", "\r\n", "\r")) {
            val s = CueParser.parse("﻿" + body.replace("\n", nl))
            assertEquals(2, s.files.single().tracks.size, "nl=${nl.length}")
            assertEquals("X", s.files.single().tracks[0].title)
            assertEquals(180_000L, s.files.single().tracks[1].index01Ms)
        }
    }

    @Test fun missingQuotes() {
        val s = CueParser.parse("FILE my album.flac WAVE\nTRACK 1 AUDIO\nTITLE Hello World\nPERFORMER Someone\nREM GENRE Jazz\nINDEX 1 00:01:00\n")
        assertEquals("my album.flac", s.files.single().name)
        val t = s.files.single().tracks.single()
        assertEquals("Hello World", t.title)
        assertEquals("Someone", t.performer)
        assertEquals("Jazz", t.genre)
        assertEquals(1000L, t.index01Ms)
        assertEquals("a b.mp3", CueParser.parse("FILE a b.mp3\nTRACK 01 AUDIO\nINDEX 01 00:00:00").files.single().name)
    }

    @Test fun multiFileIsFlaggedButParsed() {
        val s = CueParser.parse(
            "FILE \"1.flac\" WAVE\nTRACK 01 AUDIO\nINDEX 01 00:00:00\nFILE \"2.flac\" WAVE\nTRACK 02 AUDIO\nINDEX 01 00:00:00\n",
        )
        assertFalse(s.isSingleFile)
        assertEquals(listOf("1.flac", "2.flac"), s.files.map { it.name })
        assertEquals(2, s.files[1].tracks.single().no)
        assertTrue(s.toTracks(1000).isEmpty())
    }

    @Test fun frameRounding() {
        assertEquals(0L, CueParser.parseTimestamp("00:00:00"))
        assertEquals(13L, CueParser.parseTimestamp("00:00:01")) // 13.33
        assertEquals(27L, CueParser.parseTimestamp("00:00:02")) // 26.67
        assertEquals(493L, CueParser.parseTimestamp("00:00:37")) // 493.33
        assertEquals(987L, CueParser.parseTimestamp("00:00:74")) // 986.67
        assertEquals(1000L, CueParser.parseTimestamp("00:00:75")) // tolerant of overflow frames
        assertEquals(62_520L, CueParser.parseTimestamp("01:01:39")) // 39 frames = 520 ms
        assertEquals(74L * 60_000 + 59_000 + 987, CueParser.parseTimestamp("74:59:74"))
        assertNull(CueParser.parseTimestamp("1:2"))
        assertNull(CueParser.parseTimestamp("aa:bb:cc"))
    }

    @Test fun garbageNeverThrows() {
        val inputs = listOf(
            "", "\u0000\u0001\u0002", "TRACK", "TRACK x AUDIO", "INDEX 01", "INDEX 01 zz", "FILE", "FILE \"", "TITLE \"unterminated",
            "REM", "REM ", "INDEX 01 00:00:00", "FILE \"a\" WAVE\nINDEX 01 00:00:00", "﻿﻿\r\r\n\n", "💥 ✓ ü ☃",
            "TRACK 01 AUDIO\nINDEX 01 99999999999999999999:00:00",
        )
        for (i in inputs) {
            val s = CueParser.parse(i)
            s.toTracks(1000)
            s.toTracks(0)
        }
        assertTrue(CueParser.parse("garbage in\nno structure").files.isEmpty())
        // a track without a FILE still parses; tracks without INDEX 01 are skipped
        val s = CueParser.parse("TRACK 01 AUDIO\nTITLE \"a\"\nTRACK 02 AUDIO\nINDEX 01 00:10:00")
        assertEquals(listOf(2), s.toTracks(60_000).map { it.no })
    }
}
