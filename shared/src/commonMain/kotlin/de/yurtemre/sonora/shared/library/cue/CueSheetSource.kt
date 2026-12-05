package de.yurtemre.sonora.shared.library.cue

/** Platform part of CUE discovery: reads the `.cue` files of a picked SAF tree (never the whole device). */
fun interface CueSheetSource {
    /** Decoded sheets under [treeUri]; empty when the tree cannot be listed. Never throws. */
    suspend fun read(treeUri: String): List<FoundCue>
}
