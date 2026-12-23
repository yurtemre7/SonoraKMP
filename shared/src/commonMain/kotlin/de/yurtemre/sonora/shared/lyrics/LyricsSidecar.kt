package de.yurtemre.sonora.shared.lyrics

/** The folder of a song, as far as saving a lyrics file into it needs (`java.io.File`, a SAF tree, a test's map). */
interface SidecarFolder {
    /** Every file name in the folder; null when it can't be listed (an existing file could then not be seen). */
    fun names(): List<String>?

    /** Writes a new file; false, with nothing changed, when [name] is already taken. Throws when writing fails. */
    fun create(name: String, bytes: ByteArray): Boolean

    /** Replaces the content of the existing file [name]. Throws when writing fails (the old content is kept). */
    fun replace(name: String, bytes: ByteArray)
}

sealed interface SidecarSave {
    data class Saved(val name: String) : SidecarSave

    /** The file [name] is already there and the user has not confirmed replacing it. Nothing was changed. */
    data class Exists(val name: String) : SidecarSave
    data class Failed(val detail: String) : SidecarSave
}

/**
 * LIB-28 (D-124): saves fetched lyrics as a file next to the song, under the name the app (and other players) look for
 * (LIB-24): `<song>.lrc` for synced lyrics, `<song>.txt` for plain ones. An existing `.lrc` is always the target, since
 * it would win over a new `.txt`; an existing `.txt` stays when a new `.lrc` is saved next to it. A file that is there
 * is only replaced when its own name was confirmed.
 */
object LyricsSidecar {
    /** [replace] is the file name the user agreed to replace, from an earlier [SidecarSave.Exists]. */
    fun save(folder: SidecarFolder, audioFileName: String, text: String, replace: String? = null): SidecarSave {
        val dot = audioFileName.lastIndexOf('.')
        if (dot <= 0) return SidecarSave.Failed("no file name: $audioFileName")
        val names = folder.names() ?: return SidecarSave.Failed("folder can't be listed")
        val ext = if (LyricsParser.parse(text)?.isSynchronized == true) "lrc" else "txt"
        val existing = SidecarNames(names).pick(audioFileName)?.takeIf { it.endsWith(".lrc", ignoreCase = true) || ext == "txt" }
        val bytes = text.encodeToByteArray()
        if (existing != null) {
            if (existing != replace) return SidecarSave.Exists(existing)
            folder.replace(existing, bytes)
            return SidecarSave.Saved(existing)
        }
        val name = "${audioFileName.substring(0, dot)}.$ext"
        return if (folder.create(name, bytes)) SidecarSave.Saved(name) else SidecarSave.Exists(name)
    }
}
