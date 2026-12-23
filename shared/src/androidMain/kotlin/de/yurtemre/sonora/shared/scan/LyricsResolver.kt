package de.yurtemre.sonora.shared.scan

import de.yurtemre.sonora.shared.lyrics.LyricsParser
import de.yurtemre.sonora.shared.lyrics.LyricsQuality
import de.yurtemre.sonora.shared.model.Lyrics
import de.yurtemre.sonora.shared.model.Song

/** Lyrics for display. [fromLrclib] marks a copy fetched from LRCLIB (credit line, shown even for hidden originals). */
data class ResolvedLyrics(val lyrics: Lyrics, val fromLrclib: Boolean)

/**
 * What [LyricsResolver.remove] changed, so [LyricsResolver.undo] can put it back. [hadFlag] is the song's `has_lyrics`
 * value before the removal; Undo restores exactly that.
 */
sealed interface LyricsRemoval {
    val songPath: String
    val hadFlag: Boolean
    /** The fetched copy was deleted ([text] is kept in memory only for Undo) and the path hidden so a bulk fetch skips it. */
    data class Fetched(
        override val songPath: String, override val hadFlag: Boolean, val text: String, val wasHidden: Boolean,
    ) : LyricsRemoval
    /** The song's own (embedded or sidecar) lyrics were hidden in the app. */
    data class Hidden(override val songPath: String, override val hadFlag: Boolean) : LyricsRemoval
}

/**
 * The one place that decides which lyrics a song shows. Order: the song's own sidecar / embedded lyrics (unless the user
 * hid them, or they are only a placeholder such as "instrumental, please enjoy", see [LyricsQuality]), then a copy
 * fetched from LRCLIB. A fetched copy always shows, also for a hidden song, so bad lyrics can be replaced by good ones.
 */
class LyricsResolver(
    private val fetched: FetchedLyricsStore,
    private val hidden: HiddenLyricsStore,
    /** Where embedded-lyrics knowledge learnt by [load] (with a song) is kept for the scan's `has_lyrics` flag. */
    private val flagCache: LyricsFlagCache? = null,
) {
    fun load(songPath: String): ResolvedLyrics? = resolve(songPath).first

    /**
     * [load] for a library song. When the song's embedded lyrics had to be read (no usable sidecar), the answer is
     * remembered for this file version ([Song.lastModifiedMs] / [Song.fileSize]) so the next sync's `has_lyrics` agrees
     * also for songs whose tags the scan never reads (MediaStore).
     */
    fun load(song: Song): ResolvedLyrics? {
        val (shown, embedded) = resolve(song.filePath)
        val cache = flagCache
        val mtime = song.lastModifiedMs
        val size = song.fileSize
        if (embedded != null && cache != null && mtime != null && size != null) {
            runCatching { cache.recordEmbedded(song.filePath, mtime, size, embedded) }
        }
        return shown
    }

    /** What shows, plus whether usable embedded lyrics were found (null = not looked at). */
    private fun resolve(songPath: String): Pair<ResolvedLyrics?, Boolean?> {
        val (own, embedded) = if (hidden.isHidden(songPath)) null to null else ownLyrics(songPath)
        if (own != null) return ResolvedLyrics(own, fromLrclib = false) to embedded
        val copy = fetched.load(songPath)?.takeUnless { LyricsQuality.isPlaceholder(it) }?.let { ResolvedLyrics(it, fromLrclib = true) }
        return copy to embedded
    }

    /** Sidecar first; a placeholder-only sidecar falls back to the lyrics embedded in the file's tags. */
    private fun ownLyrics(songPath: String): Pair<Lyrics?, Boolean?> {
        fun usable(l: Lyrics?) = l?.takeUnless { LyricsQuality.isPlaceholder(it) }
        val sidecar = usable(runCatching { LyricsLocator.readText(songPath)?.let { LyricsParser.parse(it) } }.getOrNull())
        if (sidecar != null) return sidecar to null
        val embedded = usable(runCatching { LyricsLocator.loadEmbedded(songPath) }.getOrNull())
        return embedded to (embedded != null)
    }

    fun isHidden(songPath: String): Boolean = hidden.isHidden(songPath)

    fun hiddenCount(): Int = hidden.count()

    /**
     * Removes what the song currently shows: a fetched copy is deleted (and the path hidden, so a bulk fetch does not
     * bring it back), own lyrics are hidden. [hadFlag] is the song's current `has_lyrics`. Null when there is nothing
     * to remove or the path cannot be stored.
     */
    fun remove(songPath: String, hadFlag: Boolean): LyricsRemoval? {
        val shown = load(songPath) ?: return null
        return if (shown.fromLrclib) {
            val text = fetched.readText(songPath) ?: return null
            val wasHidden = hidden.isHidden(songPath)
            fetched.delete(songPath)
            hidden.hide(songPath)
            LyricsRemoval.Fetched(songPath, hadFlag, text, wasHidden)
        } else {
            if (!hidden.hide(songPath)) return null
            LyricsRemoval.Hidden(songPath, hadFlag)
        }
    }

    fun undo(removal: LyricsRemoval) {
        when (removal) {
            is LyricsRemoval.Fetched -> {
                fetched.save(removal.songPath, removal.text)
                if (!removal.wasHidden) hidden.unhide(removal.songPath)
            }
            is LyricsRemoval.Hidden -> hidden.unhide(removal.songPath)
        }
    }

    /** Brings the song's own lyrics back. */
    fun showOriginal(songPath: String) = hidden.unhide(songPath)

    /**
     * After the fetched copy was saved as a file next to the song: that file becomes the song's lyrics, so the private
     * copy goes and a hide mark (it was for the lyrics from before) is lifted. Only when the file really reads back as
     * the same text; else nothing changes and the fetched copy keeps showing (a folder only reachable through SAF).
     */
    fun adoptSidecar(songPath: String): Boolean {
        val text = fetched.readText(songPath) ?: return false
        if (LyricsLocator.readText(songPath) != text) return false
        hidden.unhide(songPath)
        fetched.delete(songPath)
        return true
    }

    /** Clears every hide mark; returns the paths that were hidden (their `hasLyrics` flag needs a refresh). */
    fun restoreAll(): Set<String> = hidden.clear()

    /** The exact `has_lyrics` flag for one song right now (reads its lyrics; for a single song after a user action). */
    fun hasLyricsFlag(songPath: String): Boolean = load(songPath) != null

    companion object {
        /**
         * The `has_lyrics` rule, the same decision as [load]: a usable fetched copy always counts (placeholders are
         * never saved); otherwise, unless the user hid the song's own lyrics, a usable (non-placeholder) sidecar or
         * usable embedded lyrics. [LyricsFlagPass] feeds it from cached facts during a sync.
         */
        fun flag(hidden: Boolean, sidecarUsable: Boolean, embeddedUsable: Boolean, fetched: Boolean): Boolean =
            fetched || (!hidden && (sidecarUsable || embeddedUsable))

        /**
         * [flag] for one song from its files, uncached (reads the sidecar and, without a usable one, the tags). For a
         * single song or a test; a sync uses [LyricsFlagPass], which reads only what changed. A sidecar that only the
         * SAF [index] can see cannot be read here and counts when it exists.
         */
        fun hasLyrics(songPath: String, fetched: FetchedLyricsStore, isHidden: Boolean, index: TreeSidecarIndex?): Boolean {
            if (fetched.has(songPath)) return true
            if (isHidden) return false
            val text = LyricsLocator.readText(songPath)
            val sidecarUsable = if (text != null) !LyricsQuality.isPlaceholderText(text) else index?.lyricsUriFor(songPath) != null
            return sidecarUsable || !LyricsQuality.isPlaceholder(runCatching { LyricsLocator.loadEmbedded(songPath) }.getOrNull())
        }
    }
}
