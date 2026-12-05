package de.yurtemre.sonora.tile

import de.yurtemre.sonora.widget.WidgetState

/** What a tap on the Quick Settings tile does. */
enum class TileAction { TogglePlayback, OpenApp }

/** What the Quick Settings tile shows and does for a given playback snapshot. Pure, so it is unit tested. */
data class PlaybackTileModel(
    val label: String,
    val subtitle: String?,
    val active: Boolean,
    val action: TileAction,
) {
    companion object {
        /**
         * Playing: the song title is the label, the artist the subtitle, the tile is on. Paused with a song loaded:
         * [idleLabel] with the song as subtitle, off, a tap resumes. Nothing loaded: [idleLabel], a tap opens the app.
         */
        fun from(state: WidgetState, idleLabel: String): PlaybackTileModel {
            val title = state.title?.takeIf { it.isNotBlank() }
            val artist = state.artist?.takeIf { it.isNotBlank() }
            return when {
                !state.hasTrack -> PlaybackTileModel(idleLabel, null, false, TileAction.OpenApp)
                state.playing -> PlaybackTileModel(title ?: idleLabel, artist, true, TileAction.TogglePlayback)
                else -> PlaybackTileModel(idleLabel, title, false, TileAction.TogglePlayback)
            }
        }
    }
}
