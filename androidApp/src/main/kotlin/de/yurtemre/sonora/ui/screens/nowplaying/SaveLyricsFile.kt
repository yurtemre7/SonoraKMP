package de.yurtemre.sonora.ui.screens.nowplaying

import android.widget.Toast
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import de.yurtemre.sonora.R
import de.yurtemre.sonora.permissions.TagAccessDialogs
import de.yurtemre.sonora.permissions.rememberTagAccessFixer
import de.yurtemre.sonora.platform.LyricsFileAccess
import de.yurtemre.sonora.shared.fileops.AccessGrant
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.scan.FetchedLyricsStore
import de.yurtemre.sonora.shared.scan.LyricsResolver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A file that is already there ([name]); replacing it needs the user's yes. */
private data class ReplaceQuestion(val song: Song, val name: String)

/** A save that waits for [grant]. It keeps its own song: the player may move on while the settings page is open. */
private data class WaitingSave(val song: Song, val replace: String?, val grant: AccessGrant)

/**
 * LIB-28 (D-124): the *Save next to song* action for lyrics fetched from LRCLIB. Returns the function that saves one
 * song's fetched copy; its dialogs (file access, replace an existing file) are part of this composable. A save that
 * had to ask for access continues by itself once it is given. [scope] outlives the view, so a save is never cut off.
 */
@Composable
internal fun rememberLyricsFileSaver(
    store: FetchedLyricsStore,
    resolver: LyricsResolver,
    scope: CoroutineScope,
    snackbarHostState: SnackbarHostState?,
    onSaved: () -> Unit,
): (Song) -> Unit {
    val context = LocalContext.current
    val res = LocalResources.current
    var question by remember { mutableStateOf<ReplaceQuestion?>(null) }
    var waiting by remember { mutableStateOf<WaitingSave?>(null) }
    var retry by remember { mutableStateOf<(WaitingSave) -> Unit>({}) }
    val fixer = rememberTagAccessFixer(onChanged = { waiting?.let { waiting = null; retry(it) } })

    fun tell(text: String) {
        scope.launch(Dispatchers.Main) {
            if (snackbarHostState == null) Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
            else {
                snackbarHostState.currentSnackbarData?.dismiss()
                snackbarHostState.showSnackbar(text)
            }
        }
    }

    /** [asked] is the grant that was just asked for: still missing means the user said no, so it is not asked again. */
    fun save(song: Song, replace: String?, asked: AccessGrant?) {
        scope.launch(Dispatchers.Main) {
            val text = withContext(Dispatchers.IO) { store.readText(song.filePath) }
            val result = if (text == null) LyricsFileAccess.Result.Failed else LyricsFileAccess.save(context, song.filePath, text, replace)
            when (result) {
                is LyricsFileAccess.Result.Saved -> {
                    withContext(Dispatchers.IO) { resolver.adoptSidecar(song.filePath) }
                    onSaved()
                    tell(res.getString(R.string.lyrics_save_done, result.name))
                }
                is LyricsFileAccess.Result.Exists -> question = ReplaceQuestion(song, result.name)
                is LyricsFileAccess.Result.NeedsGrant ->
                    if (result.grant == asked) tell(res.getString(R.string.lyrics_save_no_access))
                    else {
                        waiting = WaitingSave(song, replace, result.grant)
                        fixer.fix(result.grant, result.tree, result.path)
                    }
                LyricsFileAccess.Result.Failed -> tell(res.getString(R.string.lyrics_save_failed))
            }
        }
    }
    retry = { save(it.song, it.replace, it.grant) }

    AppThemedPopup {
        TagAccessDialogs(
            fixer,
            allFilesTitle = R.string.lyrics_save_access_title,
            allFilesBody = R.string.lyrics_save_access_body,
            onDeclined = { waiting = null },
        )
        question?.let { q ->
            AlertDialog(
                onDismissRequest = { question = null },
                title = { Text(stringResource(R.string.lyrics_save_exists_title)) },
                text = { Text(stringResource(R.string.lyrics_save_exists_body, q.name)) },
                confirmButton = {
                    TextButton(onClick = { question = null; save(q.song, q.name, null) }) { Text(stringResource(R.string.lyrics_save_replace)) }
                },
                dismissButton = { TextButton(onClick = { question = null }) { Text(stringResource(R.string.lyrics_save_keep)) } },
            )
        }
    }
    return { song -> save(song, null, null) }
}
