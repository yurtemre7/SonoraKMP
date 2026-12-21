package de.yurtemre.sonora.shared.fileops

/**
 * D-121: the container a file really is, read from its first bytes, not its name (yt-dlp and friends often save AAC
 * as `.mp3` or Opus as `.ogg`). [editable] says whether the tag editors can read and write it; [taggerExt] is the
 * extension the tag library needs to pick the right reader (the cache copy is named with it).
 */
enum class AudioContainer(val label: String, val editable: Boolean, val taggerExt: String?) {
    Mp3("MP3", true, "mp3"),
    Flac("FLAC", true, "flac"),
    Mp4("MP4 (M4A)", true, "m4a"),
    OggVorbis("Ogg Vorbis", true, "ogg"),

    /** Ogg Opus (`.opus`, or Opus inside `.ogg`): written by our own OpusTags writer, not jaudiotagger. */
    OggOpus("Opus", true, "opus"),
    Wav("WAV", true, "wav"),
    Aiff("AIFF", true, "aif"),
    Asf("WMA", true, "wma"),
    Dsf("DSF", true, "dsf"),
    OggFlac("Ogg FLAC", false, null),
    OggOther("Ogg", false, null),
    Aac("AAC (ADTS)", false, null),
    ThreeGp("3GP", false, null),
    Amr("AMR", false, null),
    Matroska("Matroska/WebM", false, null),
    Midi("MIDI", false, null),
    Ape("APE", false, null),
    WavPack("WavPack", false, null),
    MpegTs("MPEG-TS", false, null),
    Dff("DSDIFF", false, null),
    RealMedia("RealMedia", false, null),
    Ac3("AC-3", false, null),
    Unknown("unknown", false, null),
}

object AudioFormatSniffer {
    /** Bytes [sniff] wants: enough for an Ogg page header with a full segment table plus the first packet's magic. */
    const val HEAD_BYTES = 512

    /** The container of a file starting with [head], falling back to its extension [ext] when the bytes are unknown. */
    fun sniff(head: ByteArray, ext: String): AudioContainer {
        val magic = byMagic(head) ?: return byExtension(ext)
        // An ID3v2 tag can sit in front of FLAC or raw AAC too; only the bytes after it would tell, so trust the name.
        if (magic == AudioContainer.Mp3 && ascii(head, 0, "ID3")) {
            val named = byExtension(ext)
            if (named == AudioContainer.Flac || named == AudioContainer.Aac) return named
        }
        return magic
    }

    fun byExtension(ext: String): AudioContainer = when (ext.lowercase()) {
        "mp3" -> AudioContainer.Mp3
        "flac" -> AudioContainer.Flac
        "m4a", "m4b", "m4p", "mp4" -> AudioContainer.Mp4
        "ogg", "oga" -> AudioContainer.OggVorbis
        "opus" -> AudioContainer.OggOpus
        "wav" -> AudioContainer.Wav
        "aif", "aiff", "aifc" -> AudioContainer.Aiff
        "wma" -> AudioContainer.Asf
        "dsf" -> AudioContainer.Dsf
        "aac" -> AudioContainer.Aac
        "3gp", "3g2" -> AudioContainer.ThreeGp
        "amr" -> AudioContainer.Amr
        "mkv", "mka", "webm" -> AudioContainer.Matroska
        "mid", "midi" -> AudioContainer.Midi
        "ape" -> AudioContainer.Ape
        "wv" -> AudioContainer.WavPack
        "ts" -> AudioContainer.MpegTs
        "dff" -> AudioContainer.Dff
        "ra", "rm" -> AudioContainer.RealMedia
        "ac3" -> AudioContainer.Ac3
        else -> AudioContainer.Unknown
    }

    private fun byMagic(h: ByteArray): AudioContainer? {
        if (h.size < 4) return null
        return when {
            ascii(h, 0, "ID3") -> AudioContainer.Mp3
            ascii(h, 0, "fLaC") -> AudioContainer.Flac
            ascii(h, 0, "OggS") -> ogg(h)
            ascii(h, 0, "RIFF") && ascii(h, 8, "WAVE") -> AudioContainer.Wav
            ascii(h, 0, "FORM") && (ascii(h, 8, "AIFF") || ascii(h, 8, "AIFC")) -> AudioContainer.Aiff
            ascii(h, 0, "FRM8") -> AudioContainer.Dff
            ascii(h, 0, "DSD ") -> AudioContainer.Dsf
            ascii(h, 4, "ftyp") -> if (ascii(h, 8, "3g")) AudioContainer.ThreeGp else AudioContainer.Mp4
            MP4_BOXES.any { ascii(h, 4, it) } -> AudioContainer.Mp4
            startsWith(h, ASF_GUID) -> AudioContainer.Asf
            startsWith(h, EBML) -> AudioContainer.Matroska
            ascii(h, 0, "#!AMR") -> AudioContainer.Amr
            ascii(h, 0, "MThd") -> AudioContainer.Midi
            ascii(h, 0, "MAC ") -> AudioContainer.Ape
            ascii(h, 0, "wvpk") -> AudioContainer.WavPack
            ascii(h, 0, ".RMF") -> AudioContainer.RealMedia
            u(h, 0) == 0x0B && u(h, 1) == 0x77 -> AudioContainer.Ac3
            h.size > 188 && u(h, 0) == 0x47 && u(h, 188) == 0x47 -> AudioContainer.MpegTs
            u(h, 0) == 0xFF && (u(h, 1) and 0xE0) == 0xE0 ->
                // MPEG audio frame sync; layer bits 00 are reserved there and mean an ADTS (AAC) header instead.
                if ((u(h, 1) and 0x06) == 0) AudioContainer.Aac else AudioContainer.Mp3
            else -> null
        }
    }

    /** The codec of an Ogg stream, by the magic of the first packet on the first page. */
    private fun ogg(h: ByteArray): AudioContainer {
        if (h.size < 27) return AudioContainer.OggOther
        val segments = u(h, 26)
        val start = 27 + segments
        return when {
            ascii(h, start, "OpusHead") -> AudioContainer.OggOpus
            u(h, start) == 1 && ascii(h, start + 1, "vorbis") -> AudioContainer.OggVorbis
            u(h, start) == 0x7F && ascii(h, start + 1, "FLAC") -> AudioContainer.OggFlac
            h.size < start + 8 -> AudioContainer.OggVorbis // header cut off: let the reader decide
            else -> AudioContainer.OggOther
        }
    }

    private val MP4_BOXES = listOf("moov", "mdat", "free", "skip", "wide")
    private val ASF_GUID = intArrayOf(0x30, 0x26, 0xB2, 0x75, 0x8E, 0x66, 0xCF, 0x11)
    private val EBML = intArrayOf(0x1A, 0x45, 0xDF, 0xA3)

    private fun u(h: ByteArray, i: Int): Int = if (i in h.indices) h[i].toInt() and 0xFF else -1

    private fun ascii(h: ByteArray, at: Int, s: String): Boolean =
        at >= 0 && h.size >= at + s.length && s.indices.all { h[at + it].toInt() == s[it].code }

    private fun startsWith(h: ByteArray, magic: IntArray): Boolean = h.size >= magic.size && magic.indices.all { u(h, it) == magic[it] }
}
