package de.yurtemre.sonora.shared.model

/** Configurable action triggered by swiping left or right on a song row. */
enum class SongSwipeAction(val storageName: String) {
    PlayNext("play_next"),
    AddToQueue("add_to_queue"),
    ToggleFavorite("toggle_favorite"),
    Off("off"),
    ;

    companion object {
        fun fromStorage(raw: String?, default: SongSwipeAction): SongSwipeAction =
            entries.firstOrNull { it.storageName == raw } ?: default
    }
}
