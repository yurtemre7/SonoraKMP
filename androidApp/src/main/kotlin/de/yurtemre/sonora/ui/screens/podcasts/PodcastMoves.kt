package de.yurtemre.sonora.ui.screens.podcasts

import android.content.res.Resources
import androidx.annotation.PluralsRes
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalResources
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.yurtemre.sonora.R
import de.yurtemre.sonora.shared.library.PodcastRule
import de.yurtemre.sonora.shared.library.cue.CueVirtualSongs
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.repo.api.PodcastRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import org.koin.compose.koinInject

/** Moves files between the library and Podcasts, with a message and Undo. */
@Stable
class PodcastMoves(
    private val repo: PodcastRepository,
    private val snackbar: SnackbarHostState,
    private val res: Resources,
    private val scope: CoroutineScope,
    /** Null until it was read: nothing is offered before. */
    private val rule: PodcastRule?,
) {
    /** Where [songs] can go: true = Podcasts, false = the library, null = nowhere (the tracks of a CUE sheet). */
    fun target(songs: List<Song>): Boolean? {
        val r = rule ?: return null
        val files = songs.filterNot { CueVirtualSongs.isVirtual(it.id) }
        return if (files.isEmpty()) null else !files.all(r::isPodcast)
    }

    fun move(songs: List<Song>, toPodcasts: Boolean) =
        choose(songs, toPodcasts, if (toPodcasts) R.plurals.podcasts_snack_here else R.plurals.podcasts_snack_library)

    /** The user looked at [songs] and they are podcasts indeed. */
    fun keep(songs: List<Song>) = choose(songs, true, R.plurals.podcasts_snack_kept)

    private fun choose(songs: List<Song>, podcast: Boolean, @PluralsRes message: Int) {
        val paths = songs.filterNot { CueVirtualSongs.isVirtual(it.id) }.mapTo(LinkedHashSet()) { it.filePath }
        if (paths.isEmpty()) return
        // The menu or selection bar that asked is gone by the time this runs, and Undo has to outlive it.
        scope.launch(NonCancellable) {
            val before = repo.choose(paths, podcast)
            snackbar.currentSnackbarData?.dismiss()
            val r = snackbar.showSnackbar(res.getQuantityString(message, paths.size, paths.size), res.getString(R.string.podcasts_undo), duration = SnackbarDuration.Short)
            if (r == SnackbarResult.ActionPerformed) repo.undo(before)
        }
    }
}

@Composable
fun rememberPodcastMoves(snackbar: SnackbarHostState): PodcastMoves {
    val repo: PodcastRepository = koinInject()
    val rule by repo.rule.collectAsStateWithLifecycle(null)
    val res = LocalResources.current
    val scope = rememberCoroutineScope()
    return remember(repo, snackbar, res, scope, rule) { PodcastMoves(repo, snackbar, res, scope, rule) }
}
