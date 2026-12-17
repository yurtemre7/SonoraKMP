package de.yurtemre.sonora.shared.scan

import de.yurtemre.sonora.shared.lyrics.LyricsParser
import de.yurtemre.sonora.shared.lyrics.LyricsQuality
import de.yurtemre.sonora.shared.model.Lyrics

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
class LyricsResolver(private val fetched: FetchedLyricsStore, private val hidden: HiddenLyricsStore) {
    fun load(songPath: String): ResolvedLyrics? {
        val own = if (hidden.isHidden(songPath)) null else ownLyrics(songPath)
        if (own != null) return ResolvedLyrics(own, fromLrclib = false)
        return fetched.load(songPath)?.takeUnless { LyricsQuality.isPlaceholder(it) }?.let { ResolvedLyrics(it, fromLrclib = true) }
    }

    /** Sidecar first; a placeholder-only sidecar falls back to the lyrics embedded in the file's tags. */
    private fun ownLyrics(songPath: String): Lyrics? {
        fun usable(l: Lyrics?) = l?.takeUnless { LyricsQuality.isPlaceholder(it) }
        val sidecar = runCatching { LyricsLocator.readText(songPath)?.let { LyricsParser.parse(it) } }.getOrNull()
        return usable(sidecar) ?: usable(runCatching { LyricsLocator.loadEmbedded(songPath) }.getOrNull())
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

    /** Clears every hide mark; returns the paths that were hidden (their `hasLyrics` flag needs a refresh). */
    fun restoreAll(): Set<String> = hidden.clear()

    /** The cheap `has_lyrics` flag for [songPath] right now: see [hasLyrics] (placeholders are caught lazily on load). */
    fun hasLyricsFlag(songPath: String): Boolean = hasLyrics(songPath, fetched, hidden.isHidden(songPath), null)

    companion object {
        /**
         * Scan-time rule, only existence checks (no reading, so cheap over SAF): a fetched copy counts; a sidecar counts
         * unless the song is hidden. Placeholder-only sidecars are corrected when the lyrics are first loaded.
         */
        fun hasLyrics(songPath: String, fetched: FetchedLyricsStore, isHidden: Boolean, index: TreeSidecarIndex?): Boolean =
            fetched.has(songPath) || (!isHidden && LyricsLocator.hasLyrics(songPath, index))
    }
}
