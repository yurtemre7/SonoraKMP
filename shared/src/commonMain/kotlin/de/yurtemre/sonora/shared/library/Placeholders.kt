package de.yurtemre.sonora.shared.library

/**
 * Single definition of "unknown artist / album / user name" (D8). New data stores an empty string instead of an
 * English literal; the UI localizes at display time. The legacy English literals written by earlier versions (Room
 * rows, settings, backup v1 files) are still recognised so old data and imports keep working without a migration.
 */
object Placeholders {
    /** Legacy literals persisted by earlier versions. Also the internal group key for unknown artist/album. */
    const val UNKNOWN_ARTIST = "Unknown Artist"
    const val UNKNOWN_ALBUM = "Unknown Album"
    const val LEGACY_USER_NAME = "User"

    fun isUnknownArtist(value: String?): Boolean = value.isBlankOrLiteral(UNKNOWN_ARTIST)
    fun isUnknownAlbum(value: String?): Boolean = value.isBlankOrLiteral(UNKNOWN_ALBUM)

    /** True when no real name was chosen: blank or the legacy default "User". */
    fun isDefaultUserName(value: String?): Boolean = value.isBlankOrLiteral(LEGACY_USER_NAME)

    /** Grouping key: the shared [UNKNOWN_ARTIST] sentinel for any unknown value, else the trimmed value. */
    fun artistKey(value: String?): String = if (isUnknownArtist(value)) UNKNOWN_ARTIST else value!!.trim()
    fun albumKey(value: String?): String = if (isUnknownAlbum(value)) UNKNOWN_ALBUM else value!!.trim()

    private fun String?.isBlankOrLiteral(literal: String): Boolean =
        this == null || trim().let { it.isEmpty() || it.equals(literal, ignoreCase = true) }
}
