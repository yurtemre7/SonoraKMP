package de.yurtemre.sonora.shared.scan

import android.content.Context
import android.net.Uri
import de.yurtemre.sonora.shared.library.cue.CueSheetSource
import de.yurtemre.sonora.shared.library.cue.CueText
import de.yurtemre.sonora.shared.library.cue.FoundCue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext

/**
 * Finds `.cue` files in a SAF tree picked with the folder picker (one `DocumentsContract` walk) and decodes them
 * with [CueText]. Real sheets are a few KB; anything above [MAX_BYTES] is skipped.
 */
class TreeCueSheetSource(private val context: Context) : CueSheetSource {
    override suspend fun read(treeUri: String): List<FoundCue> = withContext(Dispatchers.IO) {
        val tree = runCatching { Uri.parse(treeUri) }.getOrNull() ?: return@withContext emptyList()
        val cues = ArrayList<TreeFile>()
        try {
            TreeWalker.walk(context.contentResolver, tree) { f ->
                if (f.path.endsWith(".cue", ignoreCase = true) && f.size <= MAX_BYTES) cues += f
            }
        } catch (_: Exception) {
            // A partial listing still yields the sheets seen so far.
        }
        cues.mapNotNull { f ->
            try {
                val bytes = f.uri?.let { context.contentResolver.openInputStream(it) }?.use { it.readBytes() } ?: return@mapNotNull null
                FoundCue(f.path, CueText.decode(bytes))
            } catch (_: Exception) {
                null
            }
        }
    }

    companion object {
        const val MAX_BYTES = 1_000_000L
    }
}
