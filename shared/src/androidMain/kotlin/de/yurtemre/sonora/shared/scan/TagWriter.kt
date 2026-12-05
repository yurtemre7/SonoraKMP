package de.yurtemre.sonora.shared.scan

import de.yurtemre.sonora.shared.library.TagEdit
import org.jaudiotagger.audio.AudioFileIO
import org.jaudiotagger.tag.FieldKey
import org.jaudiotagger.tag.Tag
import org.jaudiotagger.tag.images.StandardArtwork
import java.io.File
import java.util.logging.Level
import java.util.logging.Logger

/**
 * Reads and writes the editable tag fields with jaudiotagger. Works on a real [File]: callers copy the audio
 * file to a temp file first when they only have a content URI (scoped storage), then copy the result back.
 */
object TagWriter {
    init {
        try { Logger.getLogger("org.jaudiotagger").level = Level.OFF } catch (_: Throwable) {}
    }

    /**
     * The file's own tags as an editable form (what is really stored, not what the library row happens to hold),
     * or null when the file can't be read. [fallbackTitle] is used when the file has no title tag.
     */
    fun readEditable(file: File, fallbackTitle: String): TagEdit? = try {
        val tag: Tag? = AudioFileIO.read(file).tag
        fun f(k: FieldKey) = try { tag?.getFirst(k)?.trim().orEmpty() } catch (_: Throwable) { "" }
        TagEdit(
            title = f(FieldKey.TITLE).ifEmpty { fallbackTitle },
            artist = f(FieldKey.ARTIST),
            album = f(FieldKey.ALBUM),
            albumArtist = f(FieldKey.ALBUM_ARTIST),
            genre = f(FieldKey.GENRE),
            year = TagReader.leadingInt(f(FieldKey.YEAR))?.toString().orEmpty(),
            track = TagReader.leadingInt(f(FieldKey.TRACK))?.toString().orEmpty(),
            disc = TagReader.leadingInt(f(FieldKey.DISC_NO))?.toString().orEmpty(),
            lyrics = try { tag?.getFirst(FieldKey.LYRICS).orEmpty() } catch (_: Throwable) { "" },
        )
    } catch (_: Throwable) { null }

    /**
     * Writes [edit] into [file]'s tags, touching only the fields that differ from [baseline] (the form as loaded
     * from this file), so e.g. a title-only edit leaves genre, lyrics and full dates alone. Blank values remove
     * that field. [cover] (JPEG or PNG bytes) replaces the front cover when non-null; null leaves the artwork alone.
     * Throws on unsupported or damaged files, so the caller can leave the original untouched.
     */
    fun write(file: File, edit: TagEdit, baseline: TagEdit, cover: ByteArray? = null) {
        val e = edit.normalized()
        val b = baseline.normalized()
        val audio = AudioFileIO.read(file)
        val tag: Tag = audio.tagOrCreateAndSetDefault
        if (e.title != b.title) set(tag, FieldKey.TITLE, e.title)
        if (e.artist != b.artist) set(tag, FieldKey.ARTIST, e.artist)
        if (e.album != b.album) set(tag, FieldKey.ALBUM, e.album)
        if (e.albumArtist != b.albumArtist) set(tag, FieldKey.ALBUM_ARTIST, e.albumArtist)
        if (e.genre != b.genre) set(tag, FieldKey.GENRE, e.genre)
        if (e.year != b.year) set(tag, FieldKey.YEAR, e.yearOrNull()?.toString().orEmpty())
        if (e.track != b.track) set(tag, FieldKey.TRACK, e.trackOrNull()?.toString().orEmpty())
        if (e.disc != b.disc) set(tag, FieldKey.DISC_NO, e.discOrNull()?.toString().orEmpty())
        if (e.lyrics != b.lyrics) set(tag, FieldKey.LYRICS, e.lyrics)
        if (cover != null) {
            val mime = imageMime(cover) ?: throw IllegalArgumentException("cover is neither JPEG nor PNG")
            val art = StandardArtwork()
            art.binaryData = cover
            art.mimeType = mime
            art.pictureType = FRONT_COVER
            tag.deleteArtworkField()
            tag.setField(art)
        }
        audio.commit()
    }

    /** ID3v2/FLAC "picture type" 3. */
    private const val FRONT_COVER = 3

    /** `image/jpeg` or `image/png` by magic number, else null. */
    fun imageMime(bytes: ByteArray): String? = when {
        bytes.size > 3 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte() -> "image/jpeg"
        bytes.size > 4 && bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte() && bytes[2] == 0x4E.toByte() && bytes[3] == 0x47.toByte() -> "image/png"
        else -> null
    }

    private fun set(tag: Tag, key: FieldKey, value: String) {
        if (value.isEmpty()) {
            try { tag.deleteField(key) } catch (_: Throwable) {}
        } else {
            tag.setField(key, value)
        }
    }
}
