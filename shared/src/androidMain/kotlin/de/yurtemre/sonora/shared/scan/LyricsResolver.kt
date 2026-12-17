package de.yurtemre.sonora.shared.scan

import android.content.ContentResolver
import de.yurtemre.sonora.shared.lyrics.LyricsParser
import de.yurtemre.sonora.shared.lyrics.LyricsQuality
import de.yurtemre.sonora.shared.model.Lyrics

/** Lyrics for display. [fromLrclib] marks a copy fetched from LRCLIB (credit line, shown even for hidden originals). */
data class ResolvedLyrics(val lyrics: Lyrics, val fromLrclib: Boolean)

/** What [LyricsResolver.remove] changed, so [LyricsResolver.undo] can put it back. */
sealed interface LyricsRemoval {
    val songPath: String
    /** The fetched copy was deleted; [text] is kept in memory only for Undo. */
    data class Fetched(override val songPath: String, val text: String) : LyricsRemoval
    /** The song's own (embedded or sidecar) lyrics were hidden in the app. */
    data class Hidden(override val songPath: String) : LyricsRemoval
}

/**
 * The one place that decides which lyrics a song shows. Order: the song's own sidecar / embedded lyrics (unless the user
 * hid them, or they are only a placeholder such as "instrumental, please enjoy", see [LyricsQuality]), then a copy
 * fetched from LRCLIB. A fetched copy always shows, also for a hidden song, so bad lyrics can be replaced by good ones.
 */
class LyricsResolver(private val fetched: FetchedLyricsStore, private val hidden: HiddenLyricsStore) {
    fun load(songPath: String): ResolvedLyrics? {
        val own = if (hidden.isHidden(songPath)) null else {
            runCatching { LyricsLocator.load(songPath) }.getOrNull()?.takeUnless { LyricsQuality.isPlaceholder(it) }
        }
        if (own != null) return ResolvedLyrics(own, fromLrclib = false)
        return fetched.load(songPath)?.takeUnless { LyricsQuality.isPlaceholder(it) }?.let { ResolvedLyrics(it, fromLrclib = true) }
    }

    fun isHidden(songPath: String): Boolean = hidden.isHidden(songPath)

    fun hiddenCount(): Int = hidden.count()

    /**
     * Removes what the song currently shows: a fetched copy is deleted, own lyrics are hidden. Null when there is
     * nothing to remove.
     */
    fun remove(songPath: String): LyricsRemoval? {
        val shown = load(songPath) ?: return null
        return if (shown.fromLrclib) {
            val text = fetched.readText(songPath) ?: return null
            fetched.delete(songPath)
            LyricsRemoval.Fetched(songPath, text)
        } else {
            hidden.hide(songPath)
            LyricsRemoval.Hidden(songPath)
        }
    }

    fun undo(removal: LyricsRemoval) {
        when (removal) {
            is LyricsRemoval.Fetched -> fetched.save(removal.songPath, removal.text)
            is LyricsRemoval.Hidden -> hidden.unhide(removal.songPath)
        }
    }

    /** Brings the song's own lyrics back. */
    fun showOriginal(songPath: String) = hidden.unhide(songPath)

    /** Clears every hide mark; returns the paths that were hidden (their `hasLyrics` flag needs a refresh). */
    fun restoreAll(): Set<String> = hidden.clear()

    /** The `has_lyrics` flag for [songPath] right now (sidecar files only, like the scan; fetched copies count). */
    fun hasLyricsFlag(songPath: String): Boolean = hasLyrics(songPath, fetched, hidden.isHidden(songPath), null, null)

    companion object {
        /**
         * Scan-time rule: a fetched copy counts; a sidecar counts unless hidden or a placeholder. With [index] and
         * [resolver] the SAF tree is consulted too.
         */
        fun hasLyrics(
            songPath: String,
            fetched: FetchedLyricsStore,
            isHidden: Boolean,
            index: TreeSidecarIndex?,
            resolver: ContentResolver?,
        ): Boolean {
            if (fetched.has(songPath)) return true
            if (isHidden) return false
            if (!LyricsLocator.hasLyrics(songPath, index)) return false
            val text = if (resolver != null) LyricsLocator.readText(songPath, resolver, index) else LyricsLocator.readText(songPath)
            // Unreadable (no direct file access): keep the old behaviour and trust that the sidecar exists.
            return text == null || !LyricsQuality.isPlaceholder(LyricsParser.parse(text))
        }
    }
}
