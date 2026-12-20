package de.yurtemre.sonora.ui.screens.nowplaying

/**
 * The three states of the Now Playing Lyrics button (D-120): off, lyrics over the cover, and the full lyrics view.
 * Pure, so the tap order is unit tested without Compose.
 */
enum class LyricsButtonState(
    /** The view the overlay shows in this state. */
    val view: NowPlayingView,
    /** Whether lyrics are drawn over the cover (only in the player view). */
    val onCover: Boolean,
) {
    Off(NowPlayingView.Player, onCover = false),
    OnCover(NowPlayingView.Player, onCover = true),
    Full(NowPlayingView.Lyrics, onCover = false);

    /**
     * What a tap leads to: off → on the cover → full → off. Without a cover (Minimalist) or from Up next and
     * Related (whose panel covers the cover), off goes straight to the full view.
     */
    fun next(view: NowPlayingView, hasCover: Boolean): LyricsButtonState = when (this) {
        Off -> if (hasCover && view == NowPlayingView.Player) OnCover else Full
        OnCover -> Full
        Full -> Off
    }

    companion object {
        /** The state shown for [view] and [lyricsOnArt]; never [OnCover] without a cover (a leftover from another style). */
        fun of(view: NowPlayingView, lyricsOnArt: Boolean, hasCover: Boolean): LyricsButtonState = when {
            view == NowPlayingView.Lyrics -> Full
            lyricsOnArt && hasCover && view == NowPlayingView.Player -> OnCover
            else -> Off
        }
    }
}
