package de.yurtemre.sonora.ui.screens.podcasts

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.yurtemre.sonora.R
import de.yurtemre.sonora.shared.repo.api.PodcastRepository
import kotlinx.coroutines.launch
import org.koin.compose.koinInject

/** How many files wait for the user to look at them; see [PodcastRepository.toRemind]. */
@Composable
fun rememberPodcastsToCheck(): Int {
    val repo: PodcastRepository = koinInject()
    val waiting by repo.toRemind.collectAsStateWithLifecycle(emptyList())
    return waiting.size
}

/**
 * The reminder on Home and in the library: files went to Podcasts because of their length alone, and a song may be among
 * them. Shows nothing while [count] is 0. "Later" is for these files only: the next new one brings it back.
 */
@Composable
fun PodcastNotice(count: Int, onCheck: () -> Unit, modifier: Modifier = Modifier) {
    val repo: PodcastRepository = koinInject()
    val scope = rememberCoroutineScope()
    // The number stays while the card folds away.
    var shown by remember { mutableIntStateOf(count) }
    if (count > 0) shown = count
    AnimatedVisibility(count > 0, modifier) {
        Surface(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            shape = MaterialTheme.shapes.medium,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            Column(Modifier.padding(start = 16.dp, top = 12.dp, end = 8.dp, bottom = 4.dp)) {
                Text(
                    pluralStringResource(R.plurals.podcasts_notice_title, shown, shown),
                    Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    stringResource(R.string.podcasts_notice_text), Modifier.padding(top = 4.dp, end = 8.dp),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(Modifier.fillMaxWidth(), Arrangement.End) {
                    TextButton(onClick = { scope.launch { repo.putOff() } }) { Text(stringResource(R.string.podcasts_notice_later)) }
                    TextButton(onClick = onCheck) { Text(stringResource(R.string.podcasts_notice_check)) }
                }
            }
        }
    }
}
