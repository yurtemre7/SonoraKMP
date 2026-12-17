package de.yurtemre.sonora.ui.screens.settings.library

import android.widget.Toast
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Lyrics
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import de.yurtemre.sonora.R
import de.yurtemre.sonora.shared.db.SongDao
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.scan.LyricsResolver
import de.yurtemre.sonora.ui.screens.settings.SettingsRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject

/**
 * Settings › Library row that brings back every song's own lyrics the user removed from the lyrics view. Shows how many
 * songs are hidden; tapping restores them all. The music files were never changed, so this only clears the in-app marks.
 */
@Composable
fun HiddenLyricsRow(songs: List<Song>) {
    val resolver = koinInject<LyricsResolver>()
    val songDao = koinInject<SongDao>()
    val context = LocalContext.current
    val done = LocalResources.current.getString(R.string.settings_lyrics_restore_done)
    val scope = rememberCoroutineScope()
    var refresh by remember { mutableIntStateOf(0) }
    val count by produceState(0, refresh) { value = withContext(Dispatchers.IO) { resolver.hiddenCount() } }
    SettingsRow(
        title = stringResource(R.string.settings_lyrics_restore_title),
        subtitle = if (count == 0) stringResource(R.string.settings_lyrics_restore_none)
        else pluralStringResource(R.plurals.settings_lyrics_restore_count, count, count),
        icon = Icons.Outlined.Lyrics,
        enabled = count > 0,
        onClick = {
            scope.launch {
                withContext(Dispatchers.IO) {
                    val restored = resolver.restoreAll()
                    // Optimistic: the lyrics file is there again; a placeholder-only one is corrected when first opened.
                    val ids = songs.filter { it.id > 0L && it.filePath in restored && resolver.hasLyricsFlag(it.filePath) }.map { it.id }
                    if (ids.isNotEmpty()) songDao.updateHasLyrics(ids, true)
                }
                refresh++
                Toast.makeText(context, done, Toast.LENGTH_SHORT).show()
            }
        },
    )
}
