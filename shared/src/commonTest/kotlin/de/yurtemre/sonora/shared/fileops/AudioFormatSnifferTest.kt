package de.yurtemre.sonora.shared.fileops

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** D-121: the container comes from the bytes, so a mismatched extension is read with the right reader. */
class AudioFormatSnifferTest {
    private fun bytes(vararg parts: Any): ByteArray {
        val out = mutableListOf<Byte>()
        for (p in parts) when (p) {
            is String -> p.forEach { out += it.code.toByte() }
            is Int -> out += p.toByte()
            is IntArray -> p.forEach { out += it.toByte() }
            is ByteArray -> out += p.toList()
        }
        return out.toByteArray()
    }

    /** An Ogg first page whose single packet starts with [magic]. */
    private fun oggPage(magic: ByteArray): ByteArray =
        bytes("OggS", 0, 2, ByteArray(8), ByteArray(4), ByteArray(4), ByteArray(4), 1, 19, magic, ByteArray(19 - magic.size))

    @Test fun oggCodecsAreToldApartFromTheFirstPacket() {
        val opus = oggPage("OpusHead".encodeToByteArray())
        assertEquals(AudioContainer.OggOpus, AudioFormatSniffer.sniff(opus, "opus"))
        // Opus inside .ogg (common from yt-dlp) is Opus, not Vorbis.
        assertEquals(AudioContainer.OggOpus, AudioFormatSniffer.sniff(opus, "ogg"))
        assertEquals(AudioContainer.OggVorbis, AudioFormatSniffer.sniff(oggPage(bytes(1, "vorbis")), "ogg"))
        assertEquals(AudioContainer.OggFlac, AudioFormatSniffer.sniff(oggPage(bytes(0x7F, "FLAC")), "oga"))
        assertEquals(AudioContainer.OggOther, AudioFormatSniffer.sniff(oggPage(bytes("Speex   ")), "ogg"))
    }

    @Test fun mismatchedExtensionsFollowTheBytes() {
        val m4a = bytes(0, 0, 0, 0x20, "ftypM4A ", ByteArray(20))
        assertEquals(AudioContainer.Mp4, AudioFormatSniffer.sniff(m4a, "mp3"))
        assertEquals(AudioContainer.ThreeGp, AudioFormatSniffer.sniff(bytes(0, 0, 0, 0x18, "ftyp3gp4", ByteArray(8)), "m4a"))
        assertEquals(AudioContainer.Flac, AudioFormatSniffer.sniff(bytes("fLaC", ByteArray(8)), "mp3"))
        assertEquals(AudioContainer.Mp3, AudioFormatSniffer.sniff(bytes("ID3", 3, 0, 0, ByteArray(10)), "m4a"))
        assertEquals(AudioContainer.Mp3, AudioFormatSniffer.sniff(intArrayOf(0xFF, 0xFB, 0x90, 0x64).map { it.toByte() }.toByteArray(), "aac"))
        assertEquals(AudioContainer.Aac, AudioFormatSniffer.sniff(intArrayOf(0xFF, 0xF1, 0x50, 0x80).map { it.toByte() }.toByteArray(), "mp3"))
        assertEquals(AudioContainer.Wav, AudioFormatSniffer.sniff(bytes("RIFF", ByteArray(4), "WAVEfmt "), "mp3"))
        assertEquals(AudioContainer.Aiff, AudioFormatSniffer.sniff(bytes("FORM", ByteArray(4), "AIFF"), "wav"))
        assertEquals(AudioContainer.Matroska, AudioFormatSniffer.sniff(intArrayOf(0x1A, 0x45, 0xDF, 0xA3).map { it.toByte() }.toByteArray(), "opus"))
        assertEquals(AudioContainer.Amr, AudioFormatSniffer.sniff(bytes("#!AMR\n"), "m4a"))
    }

    @Test fun anId3TagInFrontOfFlacTrustsTheName() {
        assertEquals(AudioContainer.Flac, AudioFormatSniffer.sniff(bytes("ID3", 4, 0, 0, ByteArray(10)), "flac"))
    }

    @Test fun unknownBytesFallBackToTheExtension() {
        val junk = ByteArray(16) { 7 }
        assertEquals(AudioContainer.Mp3, AudioFormatSniffer.sniff(junk, "MP3"))
        assertEquals(AudioContainer.OggOpus, AudioFormatSniffer.sniff(junk, "opus"))
        assertEquals(AudioContainer.Unknown, AudioFormatSniffer.sniff(junk, "xyz"))
        assertEquals(AudioContainer.Unknown, AudioFormatSniffer.sniff(ByteArray(0), ""))
    }

    @Test fun editableFormats() {
        val editable = AudioContainer.entries.filter { it.editable }.toSet()
        assertEquals(
            setOf(
                AudioContainer.Mp3, AudioContainer.Flac, AudioContainer.Mp4, AudioContainer.OggVorbis, AudioContainer.OggOpus,
                AudioContainer.Wav, AudioContainer.Aiff, AudioContainer.Asf, AudioContainer.Dsf,
            ),
            editable,
        )
        assertTrue(editable.all { it.taggerExt != null })
        assertFalse(AudioContainer.Aac.editable)
    }
}
