package de.yurtemre.sonora.shared.model

/** Configurable extra action shown in the media notification / lock-screen controls when no sleep timer runs. */
enum class NotificationAction(val storageName: String) {
    Close("close"),
    Favorite("favorite"),
    Repeat("repeat"),
    Shuffle("shuffle"),
    None("none"),
    ;

    companion object {
        fun fromStorage(raw: String?): NotificationAction =
            entries.firstOrNull { it.storageName == raw } ?: Close
    }
}
