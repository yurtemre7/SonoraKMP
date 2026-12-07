package de.yurtemre.sonora.shared.library

/**
 * The fields a batch edit can set. [Title] is never typed into the batch form: only an album lookup supplies per-song
 * titles (see `BatchTagEdit.plan`). Track and lyrics are per song and never part of a batch.
 */
enum class BatchField { Artist, AlbumArtist, Album, Genre, Year, Disc, Title }

/**
 * What the user typed into the batch form. A blank field means "keep what each song has"; there is no way to
 * clear a field for many songs at once on purpose (one tap should not wipe a library).
 */
data class BatchTagFields(
    val artist: String = "",
    val albumArtist: String = "",
    val album: String = "",
    val genre: String = "",
    val year: String = "",
    val disc: String = "",
) {
    enum class Error { BadYear, BadDisc }

    fun normalized(): BatchTagFields = copy(
        artist = artist.trim(), albumArtist = albumArtist.trim(), album = album.trim(),
        genre = genre.trim(), year = year.trim(), disc = disc.trim(),
    )

    /** True when every field is blank, i.e. nothing would change (a cover alone can still be written). */
    fun isEmpty(): Boolean = normalized().let {
        it.artist.isEmpty() && it.albumArtist.isEmpty() && it.album.isEmpty() &&
            it.genre.isEmpty() && it.year.isEmpty() && it.disc.isEmpty()
    }

    /** The first problem that blocks the batch (same number rules as the single-song editor), else null. */
    fun error(): Error? {
        val n = normalized()
        return when (TagEdit(title = "x", year = n.year, disc = n.disc).error()) {
            TagEdit.Error.BadYear -> Error.BadYear
            TagEdit.Error.BadDisc -> Error.BadDisc
            else -> null
        }
    }

    /** [current] with every non-blank field replaced; everything else (title, track, lyrics...) stays. */
    fun applyTo(current: TagEdit): TagEdit {
        val n = normalized()
        val c = current.normalized()
        return c.copy(
            artist = n.artist.ifEmpty { c.artist },
            albumArtist = n.albumArtist.ifEmpty { c.albumArtist },
            album = n.album.ifEmpty { c.album },
            genre = n.genre.ifEmpty { c.genre },
            year = n.year.ifEmpty { c.year },
            disc = n.disc.ifEmpty { c.disc },
        )
    }
}

/** One field of one song that would change. Blank text means "not set". */
data class FieldChange(val field: BatchField, val before: String, val after: String)

/** A song as the plan sees it: [current] is what the file itself holds. */
data class BatchTarget(val songId: Long, val label: String, val current: TagEdit)

/** What the batch would do to one song. [after] is the full form to write (diffed against [before] on write). */
data class SongPlan(
    val songId: Long,
    val label: String,
    val before: TagEdit,
    val after: TagEdit,
    val changes: List<FieldChange>,
    val coverChange: Boolean,
) {
    /** Nothing to write for this song. */
    val isNoop: Boolean get() = changes.isEmpty() && !coverChange
}

/** One line of the preview summary: [songCount] songs get [after] for [field]. */
data class FieldSummary(val field: BatchField, val after: String, val songCount: Int)

data class BatchPlan(val items: List<SongPlan>) {
    val toWrite: List<SongPlan> get() = items.filter { !it.isNoop }
    val unchanged: Int get() = items.count { it.isNoop }
    val coverCount: Int get() = items.count { it.coverChange }

    /** Per field and new value, how many songs change; ordered by field, then by count. */
    fun summary(): List<FieldSummary> = items.flatMap { it.changes }
        .filter { it.field != BatchField.Title } // titles differ per song; the per-song list shows them
        .groupBy { it.field to it.after }
        .map { (k, v) -> FieldSummary(k.first, k.second, v.size) }
        .sortedWith(compareBy({ it.field.ordinal }, { -it.songCount }, { it.after }))
}

object BatchTagEdit {
    /**
     * Builds the preview. Pure: it reads nothing and writes nothing. A song whose values already equal the
     * request has no changes (so a repeat of the same batch is a no-op); [withCover] marks every song for a new cover.
     * [titles] (song id to new title, from an album lookup) sets a title per song; a blank or missing entry keeps it.
     */
    fun plan(
        fields: BatchTagFields,
        targets: List<BatchTarget>,
        withCover: Boolean,
        titles: Map<Long, String> = emptyMap(),
    ): BatchPlan =
        BatchPlan(
            targets.map { t ->
                val before = t.current.normalized()
                val newTitle = titles[t.songId]?.trim().orEmpty()
                val after = fields.applyTo(before).let { if (newTitle.isNotEmpty()) it.copy(title = newTitle) else it }
                SongPlan(t.songId, t.label, before, after, diff(before, after), withCover)
            },
        )

    private fun diff(b: TagEdit, a: TagEdit): List<FieldChange> = buildList {
        if (a.title != b.title) add(FieldChange(BatchField.Title, b.title, a.title))
        if (a.artist != b.artist) add(FieldChange(BatchField.Artist, b.artist, a.artist))
        if (a.albumArtist != b.albumArtist) add(FieldChange(BatchField.AlbumArtist, b.albumArtist, a.albumArtist))
        if (a.album != b.album) add(FieldChange(BatchField.Album, b.album, a.album))
        if (a.genre != b.genre) add(FieldChange(BatchField.Genre, b.genre, a.genre))
        if (a.yearOrNull() != b.yearOrNull()) add(FieldChange(BatchField.Year, b.year, a.year))
        if (a.discOrNull() != b.discOrNull()) add(FieldChange(BatchField.Disc, b.disc, a.disc))
    }
}

/** How one file ended up. */
enum class FileOutcome { Written, WriteFailed, LibraryFailed, Skipped }

/** Per-file results of a batch run, for the report. */
data class BatchReport(val entries: List<Entry>) {
    data class Entry(val songId: Long, val label: String, val outcome: FileOutcome)

    fun count(o: FileOutcome): Int = entries.count { it.outcome == o }
    val succeeded: Int get() = count(FileOutcome.Written)
    val failed: Int get() = entries.size - succeeded - count(FileOutcome.Skipped)
    val allSucceeded: Boolean get() = entries.isNotEmpty() && failed == 0 && count(FileOutcome.Skipped) == 0
}

/** Checks for a cover image picked from the device. */
object CoverImage {
    /** Larger images bloat every file of the batch; refuse rather than write them. */
    const val MAX_BYTES = 8 * 1024 * 1024

    enum class Problem { Empty, TooLarge, NotJpegOrPng }

    fun mimeOf(bytes: ByteArray): String? = when {
        bytes.size > 3 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte() -> "image/jpeg"
        bytes.size > 4 && bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte() && bytes[2] == 0x4E.toByte() && bytes[3] == 0x47.toByte() -> "image/png"
        else -> null
    }

    fun problem(bytes: ByteArray): Problem? = when {
        bytes.isEmpty() -> Problem.Empty
        bytes.size > MAX_BYTES -> Problem.TooLarge
        mimeOf(bytes) == null -> Problem.NotJpegOrPng
        else -> null
    }
}
