package de.yurtemre.sonora.shared.library

/**
 * How the tag editors (single, batch, album lookup) reach a song's file. The library holds files MediaStore lists and,
 * when a library folder is set, files a folder walk found that MediaStore does not list (`.nomedia` trees, files
 * copied in without a media scan, some SD cards). The first go through MediaStore's write prompt; the others are
 * written directly once the app holds file access (the same grant the folder file actions use, D-103).
 */
enum class TagWriteRoute {
    /** MediaStore lists the file: write through its URI after the system write prompt (API 30+) when needed. */
    MediaStore,

    /** Not in MediaStore, but the app can write the file itself. */
    DirectFile,

    /** Not in MediaStore and not writable yet: asking for file access makes it editable. */
    NeedsAccess,

    /** Not in MediaStore and not writable even with file access (missing, or on a read-only volume). */
    Unavailable,
    ;

    companion object {
        fun pick(indexed: Boolean, writable: Boolean, hasAccess: Boolean): TagWriteRoute = when {
            indexed -> MediaStore
            writable -> DirectFile
            !hasAccess -> NeedsAccess
            else -> Unavailable
        }
    }
}
