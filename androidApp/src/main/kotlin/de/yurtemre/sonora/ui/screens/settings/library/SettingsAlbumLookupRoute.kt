package de.yurtemre.sonora.ui.screens.settings.library

import android.content.ActivityNotFoundException
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.FactCheck
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.SignalCellularAlt
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import de.yurtemre.sonora.R
import de.yurtemre.sonora.lookup.AlbumLookupController
import de.yurtemre.sonora.permissions.MediaPermissions
import de.yurtemre.sonora.shared.library.AlbumGrouper
import de.yurtemre.sonora.shared.metadata.AlbumLookupRun
import de.yurtemre.sonora.shared.metadata.BatchAlbumLookup
import de.yurtemre.sonora.shared.metadata.RunEnd
import de.yurtemre.sonora.shared.model.AlbumGroup
import de.yurtemre.sonora.shared.model.AppSettings
import de.yurtemre.sonora.shared.net.OnlineFeature
import de.yurtemre.sonora.shared.net.allowsOnline
import de.yurtemre.sonora.shared.queue.isEmpty
import de.yurtemre.sonora.shared.repo.api.LibraryRepository
import de.yurtemre.sonora.shared.settings.SettingsRepository
import de.yurtemre.sonora.ui.navigation.AlbumLookupReview
import de.yurtemre.sonora.ui.navigation.SettingsOnline
import de.yurtemre.sonora.ui.screens.settings.SettingsNote
import de.yurtemre.sonora.ui.screens.settings.SettingsRow
import de.yurtemre.sonora.ui.screens.settings.SettingsScaffold
import de.yurtemre.sonora.ui.screens.settings.SwitchRow
import de.yurtemre.sonora.ui.screens.settings.settingsGroup
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject

/**
 * Settings › Cleanup and files › Look up albums online (D-118): how many albums are candidates, Start and Stop, live progress,
 * *Include all albums*, *Also use mobile data* and the *Review matches* row. With the Online features or Metadata
 * lookup switch off it only explains and links to Settings › Online features; nothing is sent.
 */
@Composable
fun SettingsAlbumLookupRoute(onBack: () -> Unit, onNavigate: (NavKey) -> Unit = {}) {
    val settingsRepository: SettingsRepository = koinInject()
    val library: LibraryRepository = koinInject()
    val controller: AlbumLookupController = koinInject()
    val settings by settingsRepository.settings.collectAsStateWithLifecycle(AppSettings())
    val songs by library.songs.collectAsStateWithLifecycle(emptyList())
    val run by controller.run.collectAsStateWithLifecycle()
    val reviews by controller.reviews.collectAsStateWithLifecycle()
    val waiting by controller.waiting.collectAsStateWithLifecycle(false)
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var includeAll by rememberSaveable { mutableStateOf(false) }
    val lookupAllowed = settings.allowsOnline(OnlineFeature.MetadataLookup)
    val coverAllowed = settings.allowsOnline(OnlineFeature.CoverArt)
    val candidates by produceState<List<AlbumGroup>?>(null, songs, includeAll, reviews) {
        value = withContext(Dispatchers.Default) {
            BatchAlbumLookup.candidates(AlbumGrouper.build(songs), includeAll, reviews)
        }
    }
    val openReviews = reviews.count { it.open }
    val current = run

    // Android 13+: the progress notification needs POST_NOTIFICATIONS, asked on Start (best effort, like Device sync).
    // Denied: the run still starts, and the page says progress only shows here.
    var notificationsDenied by rememberSaveable { mutableStateOf(false) }
    var pendingQueue by remember { mutableStateOf<List<String>?>(null) }
    val notificationLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        notificationsDenied = !granted
        pendingQueue?.let { q -> scope.launch { controller.start(q) } }
        pendingQueue = null
    }

    fun startWithNotifications(queue: List<String>) {
        val permission = MediaPermissions.notifications
        if (permission == null || MediaPermissions.hasNotifications(context)) {
            notificationsDenied = false
            scope.launch { controller.start(queue) }
            return
        }
        pendingQueue = queue
        try {
            notificationLauncher.launch(permission)
        } catch (_: ActivityNotFoundException) {
            pendingQueue = null
            notificationsDenied = true
            scope.launch { controller.start(queue) }
        }
    }

    SettingsScaffold(stringResource(R.string.album_batch_title), onBack) {
        // A run that is going keeps its progress and Stop, also while a switch is off.
        val active = current?.active == true
        settingsGroup(
            "run", note = when {
                notificationsDenied && active -> ({ stringResource(R.string.album_batch_notifications_off) })
                !lookupAllowed -> ({ stringResource(R.string.album_batch_online_off) })
                else -> ({ stringResource(R.string.album_batch_privacy) })
            },
        ) {
            if (current != null && current.active) {
                row("progress") { RunProgress(current, waiting, settings.albumLookupMobileData) { scope.launch { controller.stop() } } }
            } else if (lookupAllowed) {
                row("start") {
                    val count = candidates
                    SettingsRow(
                        title = stringResource(R.string.album_batch_title),
                        icon = Icons.Rounded.Album,
                        subtitle = when {
                            count == null -> null
                            count.isEmpty() -> stringResource(R.string.album_batch_none)
                            includeAll -> pluralStringResource(R.plurals.album_batch_candidates_all, count.size, count.size)
                            else -> pluralStringResource(R.plurals.album_batch_candidates, count.size, count.size)
                        },
                    )
                    Button(
                        onClick = { count?.let { list -> startWithNotifications(list.map { it.key() }) } },
                        enabled = !count.isNullOrEmpty(),
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 14.dp).testTag("album_batch_start"),
                    ) { Text(stringResource(R.string.album_batch_start)) }
                }
                if (current != null) row("summary") {
                    SettingsRow(
                        title = summary(current),
                        trailing = {
                            TextButton(onClick = { scope.launch { controller.dismissSummary() } }) {
                                Text(stringResource(R.string.batch_tag_close))
                            }
                        },
                    )
                }
            }
            if (!lookupAllowed) {
                row("open_online") {
                    SettingsRow(
                        stringResource(R.string.album_batch_open_settings), chevron = true,
                        onClick = { onNavigate(SettingsOnline) },
                    )
                }
            }
        }
        if (lookupAllowed) {
            settingsGroup("options", note = if (coverAllowed) null else ({ stringResource(R.string.album_batch_cover_off) })) {
                row("include_all") {
                    SwitchRow(
                        title = stringResource(R.string.album_batch_include_all),
                        checked = includeAll,
                        onCheckedChange = { includeAll = it },
                        icon = Icons.Rounded.LibraryMusic,
                        subtitle = stringResource(R.string.album_batch_include_all_sub),
                        enabled = current?.active != true,
                    )
                }
                row("mobile_data") {
                    SwitchRow(
                        title = stringResource(R.string.album_batch_mobile_data),
                        checked = settings.albumLookupMobileData,
                        onCheckedChange = { v -> scope.launch { controller.setMobileData(v) } },
                        icon = Icons.Rounded.SignalCellularAlt,
                        subtitle = stringResource(R.string.album_batch_mobile_data_sub),
                    )
                }
            }
        }
        settingsGroup("results") {
            row("review") {
                SettingsRow(
                    title = if (openReviews > 0) pluralStringResource(R.plurals.album_batch_review_count, openReviews, openReviews)
                    else stringResource(R.string.album_batch_review_title),
                    subtitle = if (openReviews > 0) stringResource(R.string.album_batch_review_sub) else stringResource(R.string.album_batch_review_none),
                    icon = Icons.Rounded.FactCheck,
                    chevron = true,
                    onClick = { onNavigate(AlbumLookupReview) },
                )
            }
        }
        item(key = "attribution") { SettingsNote(stringResource(R.string.album_lookup_attribution), Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) }
    }
}

@Composable
private fun RunProgress(run: AlbumLookupRun, waiting: Boolean, mobileData: Boolean, onStop: () -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        SettingsRow(
            title = stringResource(
                when {
                    !waiting -> R.string.album_batch_running
                    mobileData -> R.string.album_batch_waiting_network
                    else -> R.string.album_batch_waiting_wifi
                },
            ),
            icon = Icons.Rounded.Album,
            subtitle = stringResource(R.string.album_batch_progress, run.done, run.total, BatchAlbumLookup.minutesLeft(run.remaining)),
            trailing = {
                TextButton(onClick = onStop, modifier = Modifier.testTag("album_batch_stop")) {
                    Text(stringResource(R.string.album_batch_stop))
                }
            },
        )
        LinearProgressIndicator(
            progress = { if (run.total > 0) run.done.toFloat() / run.total else 0f },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 8.dp),
        )
    }
}

@Composable
private fun summary(run: AlbumLookupRun): String = when (run.end) {
    RunEnd.Failed -> stringResource(R.string.album_batch_summary_failed)
    RunEnd.Disabled -> stringResource(R.string.album_batch_summary_disabled)
    RunEnd.Stopped -> stringResource(R.string.album_batch_summary_stopped, run.found, run.noMatch)
    else -> stringResource(R.string.album_batch_summary_finished, run.found, run.noMatch)
}
