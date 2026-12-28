package de.yurtemre.sonora.ui.components

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.Podcasts
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.semantics.semantics
import de.yurtemre.sonora.R
import de.yurtemre.sonora.platform.ShareHelper
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.ui.screens.podcasts.rememberPodcastMoves
import kotlinx.coroutines.launch

/**
 * Multi-select action bar (UI-13). Action callbacks receive the selected ids; snackbars are shown here.
 * [allIds] feeds "select all"; [shareItems] maps selected ids to files for [ShareHelper].
 */
@Composable
fun MultiSelectActionBar(
    selection: SelectionState,
    allIds: () -> Collection<Long>,
    snackbarHostState: SnackbarHostState,
    /** True when it took effect now (false: a Jam guest's call waits for the "Leave the Jam?" dialog, no snackbar). */
    onPlayNext: (Set<Long>) -> Boolean,
    onAddToQueue: (Set<Long>) -> Boolean,
    onAddToPlaylist: (Set<Long>) -> Unit,
    allFavorite: Boolean,
    onFavoriteToggle: (ids: Set<Long>, favorite: Boolean) -> Unit,
    shareItems: (Set<Long>) -> List<ShareHelper.Item>,
    /** Shown as an "Edit tags" action when non-null (batch tag edit); the caller opens its own sheet. */
    onEditTags: ((Set<Long>) -> Unit)? = null,
    /** The songs of the selected ids; adds "Move to podcasts" or "Move to library" when non-null. */
    songsOf: ((Set<Long>) -> List<Song>)? = null,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val res = LocalResources.current
    val scope = rememberCoroutineScope()
    fun snack(text: String) = scope.launch { snackbarHostState.showSnackbar(text) }
    val ids = selection.selected
    val n = ids.size
    val podcastMoves = if (songsOf == null) null else rememberPodcastMoves(snackbarHostState)

    val actions = buildList {
        fun add(icon: ImageVector, label: Int, onClick: () -> Unit) = add(SelectionAction(icon, res.getString(label), onClick = onClick))
        add(Icons.Rounded.SelectAll, R.string.selection_select_all) { selection.selectAll(allIds()) }
        add(Icons.Rounded.PlaylistPlay, R.string.selection_play_next) {
            if (onPlayNext(ids)) snack(res.getQuantityString(R.plurals.selection_snack_play_next, n, n)); selection.clear()
        }
        add(Icons.AutoMirrored.Rounded.QueueMusic, R.string.selection_add_to_queue) {
            if (onAddToQueue(ids)) snack(res.getQuantityString(R.plurals.selection_snack_queued, n, n)); selection.clear()
        }
        add(Icons.AutoMirrored.Rounded.PlaylistAdd, R.string.selection_add_to_playlist) { onAddToPlaylist(ids) }
        add(
            if (allFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
            if (allFavorite) R.string.selection_unfavorite else R.string.selection_favorite,
        ) {
            val fav = !allFavorite
            onFavoriteToggle(ids, fav)
            snack(
                res.getQuantityString(
                    if (fav) R.plurals.selection_snack_favorited else R.plurals.selection_snack_unfavorited, n, n,
                ),
            )
        }
        add(Icons.Rounded.Share, R.string.selection_share) {
            if (!ShareHelper.share(context, shareItems(ids))) snack(res.getString(R.string.selection_snack_share_failed))
        }
        if (onEditTags != null) add(Icons.Rounded.Edit, R.string.tag_edit_action) { onEditTags(ids) }
        if (songsOf != null) podcastMoves?.target(songsOf(ids))?.let { toPodcasts ->
            add(
                if (toPodcasts) Icons.Rounded.Podcasts else Icons.Rounded.LibraryMusic,
                if (toPodcasts) R.string.podcasts_move_here else R.string.podcasts_move_to_library,
            ) { podcastMoves.move(songsOf(ids), toPodcasts); selection.clear() }
        }
    }
    SelectionBar(count = n, onClose = { selection.clear() }, actions = actions, modifier = modifier)
}
