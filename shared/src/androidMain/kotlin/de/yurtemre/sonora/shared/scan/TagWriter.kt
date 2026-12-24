package de.yurtemre.sonora.shared.scan

import de.yurtemre.sonora.shared.fileops.AudioContainer
import de.yurtemre.sonora.shared.library.CoverImage
import de.yurtemre.sonora.shared.library.TagEdit
import org.jaudiotagger.audio.AudioFileIO
import org.jaudiotagger.tag.FieldKey
import org.jaudiotagger.tag.Tag
import org.jaudiotagger.tag.TagOptionSingleton
import org.jaudiotagger.audio.flac.metadatablock.MetadataBlockDataPicture
import org.jaudiotagger.audio.wav.WavOptions
import org.jaudiotagger.audio.wav.WavSaveOptions
import org.jaudiotagger.tag.flac.FlacTag
import org.jaudiotagger.tag.images.AndroidArtwork
import org.jaudiotagger.tag.vorbiscomment.VorbisCommentFieldKey
import org.jaudiotagger.tag.vorbiscomment.VorbisCommentTag
import org.jaudiotagger.tag.wav.WavTag
import java.io.File
import java.util.logging.Level
import java.util.logging.Logger

/** jaudiotagger set up for Android once per process: no AWT image classes (`isAndroid`), and quiet logging. */
object Jaudiotagger {
    @Volatile private var done = false

    fun configure() {
        if (done) return
        synchronized(this) {
            if (done) return
            try {
                val o = TagOptionSingleton.getInstance()
                o.isAndroid = true
                // WAV: prefer the ID3 chunk (it holds every field; RIFF INFO has no disc or lyrics) and write both.
                o.wavOptions = WavOptions.READ_ID3_UNLESS_ONLY_INFO
                o.wavSaveOptions = WavSaveOptions.SAVE_BOTH
            } catch (_: Throwable) {}
            try { Logger.getLogger("org.jaudiotagger").level = Level.OFF } catch (_: Throwable) {}
            done = true
        }
    }
}

/** The tags of a file can't be read or written; [message] carries the reason, [cause] the original error. */
class TagFormatException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** Changing the tags of this M4A file would break its sound (see [Mp4Layout]); nothing was changed. */
class Mp4LongOffsetsException : Exception("64-bit chunk offsets in front of the audio")

/**
 * Reads and writes the editable tag fields (D-121). Works on a private [File] whose name ends in the container's
 * [AudioContainer.taggerExt] (callers copy the audio there first): jaudiotagger for every container it supports, our own
 * [OggOpusTags] for Opus. Every failure throws with its reason; nothing is swallowed.
 */
object TagWriter {
    init {
        Jaudiotagger.configure()
    }

    /**
     * The file's own tags as an editable form (what is really stored, not what the library row happens to hold).
     * [fallbackTitle] is used when the file has no title tag. Throws [TagFormatException] when it can't be read, and
     * [Mp4LongOffsetsException] when it must not be edited.
     */
    fun read(file: File, container: AudioContainer, fallbackTitle: String): TagEdit {
        requireEditable(container)
        requireSafeLayout(file, container)
        return try {
            if (container == AudioContainer.OggOpus) readOpus(file, fallbackTitle) else readJaudiotagger(file, fallbackTitle)
        } catch (e: TagFormatException) {
            throw e
        } catch (t: Throwable) {
            throw TagFormatException(describe(t), t)
        }
    }

    /**
     * Writes [edit] into [file]'s tags, touching only the fields that differ from [baseline] (the form as loaded
     * from this file), so e.g. a title-only edit leaves genre, lyrics and full dates alone. Blank values remove
     * that field. [cover] (JPEG or PNG bytes) replaces the embedded pictures when non-null; null leaves them alone.
     * Throws on unsupported or damaged files, so the caller can leave the original untouched.
     */
    fun write(file: File, container: AudioContainer, edit: TagEdit, baseline: TagEdit, cover: ByteArray? = null) {
        requireEditable(container)
        requireSafeLayout(file, container)
        val mime = cover?.let { imageMime(it) ?: throw IllegalArgumentException("cover is neither JPEG nor PNG") }
        try {
            if (container == AudioContainer.OggOpus) writeOpus(file, edit, baseline, cover, mime) else writeJaudiotagger(file, edit, baseline, cover, mime)
        } catch (e: TagFormatException) {
            throw e
        } catch (e: OggOpusDamagedException) {
            throw e // its own reason ("damaged"), not a generic tag-format failure
        } catch (e: IllegalArgumentException) {
            throw e
        } catch (t: Throwable) {
            throw TagFormatException(describe(t), t)
        }
    }

    /** `image/jpeg` or `image/png` by magic number, else null. */
    fun imageMime(bytes: ByteArray): String? = CoverImage.mimeOf(bytes)

    private fun requireEditable(container: AudioContainer) {
        if (!container.editable) throw TagFormatException("format ${container.label} can't be edited")
    }

    private fun requireSafeLayout(file: File, container: AudioContainer) {
        if (container == AudioContainer.Mp4 && Mp4Layout.editBreaksAudio(file)) throw Mp4LongOffsetsException()
    }

    private fun describe(t: Throwable): String = "${t.javaClass.simpleName}: ${t.message.orEmpty()}"

    // ---- jaudiotagger ----

    private fun readJaudiotagger(file: File, fallbackTitle: String): TagEdit {
        val tag: Tag? = AudioFileIO.read(file).tag
        fun f(k: FieldKey) = try { tag?.getFirst(k)?.trim().orEmpty() } catch (_: Throwable) { "" }
        return TagEdit(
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
    }

    private fun writeJaudiotagger(file: File, edit: TagEdit, baseline: TagEdit, cover: ByteArray?, mime: String?) {
        val e = edit.normalized()
        val b = baseline.normalized()
        val audio = AudioFileIO.read(file)
        val fileTag: Tag = audio.tagOrCreateAndSetDefault
        // WAV: RIFF INFO has no disc or lyrics field, so edits go into the ID3 chunk (started from INFO when it is
        // new) and are mirrored back into INFO; both are saved.
        val tag: Tag = if (fileTag is WavTag) {
            if (fileTag.iD3Tag == null) fileTag.iD3Tag = WavTag.createDefaultID3Tag()
            fileTag.syncToId3FromInfoIfEmpty()
            fileTag.iD3Tag
        } else {
            fileTag
        }
        if (e.title != b.title) set(tag, FieldKey.TITLE, e.title)
        if (e.artist != b.artist) set(tag, FieldKey.ARTIST, e.artist)
        if (e.album != b.album) set(tag, FieldKey.ALBUM, e.album)
        if (e.albumArtist != b.albumArtist) set(tag, FieldKey.ALBUM_ARTIST, e.albumArtist)
        if (e.genre != b.genre) set(tag, FieldKey.GENRE, e.genre)
        if (e.year != b.year) set(tag, FieldKey.YEAR, e.yearOrNull()?.toString().orEmpty())
        if (e.track != b.track) setNumber(tag, FieldKey.TRACK, FieldKey.TRACK_TOTAL, e.trackOrNull())
        if (e.disc != b.disc) setNumber(tag, FieldKey.DISC_NO, FieldKey.DISC_TOTAL, e.discOrNull())
        if (e.lyrics != b.lyrics) set(tag, FieldKey.LYRICS, e.lyrics)
        if (cover != null && mime != null) setCover(tag, cover, mime)
        if (fileTag is WavTag) {
            fileTag.setExistingId3Tag(true)
            fileTag.syncToInfoFromId3Overwrite()
        }
        audio.commit()
    }

    /**
     * Replaces the embedded pictures. AndroidArtwork, never StandardArtwork (that pulls in java.awt / javax.imageio,
     * which Android doesn't have). FLAC and Vorbis build their picture block from the image's size, which jaudiotagger
     * reads through `setImageFromData()` — unsupported on Android — so those get the block directly (size unknown: 0).
     */
    private fun setCover(tag: Tag, cover: ByteArray, mime: String) {
        tag.deleteArtworkField()
        when (tag) {
            is FlacTag -> tag.setField(MetadataBlockDataPicture(cover, FRONT_COVER, mime, "", 0, 0, 0, 0))
            is VorbisCommentTag -> tag.setField(
                tag.createField(VorbisCommentFieldKey.METADATA_BLOCK_PICTURE, OggOpusTags.encodePicture(OggOpusTags.pictureBlock(cover, mime, FRONT_COVER))),
            )
            else -> {
                val art = AndroidArtwork()
                art.binaryData = cover
                art.mimeType = mime
                art.pictureType = FRONT_COVER
                tag.setField(art)
            }
        }
    }

    /** ID3v2/FLAC "picture type" 3. */
    private const val FRONT_COVER = 3

    private fun set(tag: Tag, key: FieldKey, value: String) {
        if (value.isEmpty()) {
            tag.deleteField(key)
        } else {
            tag.setField(key, value)
        }
    }

    /** A new number keeps the total, whether the format stores it with the number ("3/12") or beside it. */
    private fun setNumber(tag: Tag, number: FieldKey, total: FieldKey, value: Int?) {
        if (value == null) return set(tag, number, "")
        val of = tag.getFirst(total)
        set(tag, number, withTotal(value, tag.getFirst(number)))
        if ((TagReader.leadingInt(of) ?: 0) > 0 && tag.getFirst(total) != of) set(tag, total, of)
    }

    private val TOTAL = Regex("""^\s*\d*\s*/\s*(\d+)\s*$""")

    private fun withTotal(value: Int?, before: String?): String {
        val total = TOTAL.find(before.orEmpty())?.groupValues?.get(1)
        return if (value == null) "" else if (total == null) "$value" else "$value/$total"
    }

    // ---- Ogg Opus (Vorbis comments in OpusTags) ----

    private val ALBUM_ARTIST_KEYS = arrayOf("ALBUMARTIST", "ALBUM ARTIST", "ALBUM_ARTIST")
    private val YEAR_KEYS = arrayOf("DATE", "YEAR")
    private val LYRICS_KEYS = arrayOf("LYRICS", "UNSYNCEDLYRICS")
    private val TRACK_KEYS = arrayOf("TRACKNUMBER", "TRACK")
    private val DISC_KEYS = arrayOf("DISCNUMBER", "DISC")

    /** The editable fields of a Vorbis comment block (Opus). */
    fun fromComments(c: VorbisComments, fallbackTitle: String): TagEdit = TagEdit(
        title = c.first("TITLE")?.trim().orEmpty().ifEmpty { fallbackTitle },
        artist = c.first("ARTIST")?.trim().orEmpty(),
        album = c.first("ALBUM")?.trim().orEmpty(),
        albumArtist = c.first(*ALBUM_ARTIST_KEYS)?.trim().orEmpty(),
        genre = c.first("GENRE")?.trim().orEmpty(),
        year = TagReader.leadingInt(c.first(*YEAR_KEYS))?.toString().orEmpty(),
        track = TagReader.leadingInt(c.first(*TRACK_KEYS))?.toString().orEmpty(),
        disc = TagReader.leadingInt(c.first(*DISC_KEYS))?.toString().orEmpty(),
        lyrics = c.first(*LYRICS_KEYS).orEmpty(),
    )

    private fun readOpus(file: File, fallbackTitle: String): TagEdit = fromComments(OggOpusTags.read(file), fallbackTitle)

    /** Applies the changed fields of [edit] (against [baseline]) and an optional cover to [c]. */
    fun applyToComments(c: VorbisComments, edit: TagEdit, baseline: TagEdit, cover: ByteArray? = null, mime: String? = null) {
        val e = edit.normalized()
        val b = baseline.normalized()
        if (e.title != b.title) c.set(e.title, "TITLE")
        if (e.artist != b.artist) c.set(e.artist, "ARTIST")
        if (e.album != b.album) c.set(e.album, "ALBUM")
        if (e.albumArtist != b.albumArtist) c.set(e.albumArtist, *ALBUM_ARTIST_KEYS)
        if (e.genre != b.genre) c.set(e.genre, "GENRE")
        if (e.year != b.year) c.set(e.yearOrNull()?.toString().orEmpty(), *YEAR_KEYS)
        if (e.track != b.track) c.set(withTotal(e.trackOrNull(), c.first(*TRACK_KEYS)), *TRACK_KEYS)
        if (e.disc != b.disc) c.set(withTotal(e.discOrNull(), c.first(*DISC_KEYS)), *DISC_KEYS)
        if (e.lyrics != b.lyrics) c.set(e.lyrics, *LYRICS_KEYS)
        if (cover != null && mime != null) {
            c.remove(OggOpusTags.PICTURE_KEY, "COVERART", "COVERARTMIME")
            c.add(OggOpusTags.PICTURE_KEY, OggOpusTags.encodePicture(OggOpusTags.pictureBlock(cover, mime, FRONT_COVER)))
        }
    }

    private fun writeOpus(file: File, edit: TagEdit, baseline: TagEdit, cover: ByteArray?, mime: String?) {
        OggOpusTags.rewrite(file) { c -> applyToComments(c, edit, baseline, cover, mime) }
    }
}
