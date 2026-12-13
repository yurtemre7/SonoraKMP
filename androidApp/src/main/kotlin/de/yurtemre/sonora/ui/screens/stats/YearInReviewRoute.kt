package de.yurtemre.sonora.ui.screens.stats

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.yurtemre.sonora.R
import de.yurtemre.sonora.shared.library.DurationFormat
import de.yurtemre.sonora.shared.repo.api.LibraryRepository
import de.yurtemre.sonora.shared.repo.api.StatsRepository
import de.yurtemre.sonora.shared.stats.YearInReview
import de.yurtemre.sonora.shared.stats.YearReviewSummary
import de.yurtemre.sonora.ui.components.AlbumArt
import de.yurtemre.sonora.ui.components.displayArtist
import de.yurtemre.sonora.ui.components.displayTitle
import de.yurtemre.sonora.ui.theme.tabular
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.datetime.TimeZone
import org.koin.compose.koinInject
import java.util.Calendar

private const val MAX_YEAR_EVENTS = 100_000

/** 100% offline Year in Review screen built from local `play_events`. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun YearInReviewRoute(
    onBack: () -> Unit,
    statsRepo: StatsRepository = koinInject(),
    libraryRepo: LibraryRepository = koinInject(),
) {
    val currentYear = remember { Calendar.getInstance().get(Calendar.YEAR) }
    val years = remember(currentYear) { listOf(currentYear, currentYear - 1, currentYear - 2) }
    var selectedYear by rememberSaveable { mutableIntStateOf(currentYear) }
    val songs by libraryRepo.songs.collectAsStateWithLifecycle(emptyList())
    val songsById = remember(songs) { songs.associateBy { it.id } }
    val zone = remember { TimeZone.currentSystemDefault() }
    val res = LocalResources.current

    val summary by produceState<YearReviewSummary?>(null, selectedYear, songsById) {
        value = withContext(Dispatchers.Default) {
            val (fromMs, toMs) = YearInReview.yearBoundsMs(selectedYear, zone)
            val events = statsRepo.playEventsBetween(fromMs, toMs, limit = MAX_YEAR_EVENTS)
            YearInReview.compute(selectedYear, events, songsById, zone)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.year_review_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.back))
                    }
                },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                years.forEach { y ->
                    FilterChip(
                        selected = selectedYear == y,
                        onClick = { selectedYear = y },
                        label = { Text(y.toString()) },
                    )
                }
            }

            val s = summary
            if (s == null) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    androidx.compose.material3.CircularProgressIndicator()
                }
            } else if (s.isEmpty) {
                Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                    Text(
                        stringResource(R.string.year_review_empty, selectedYear),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 88.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    item(key = "hero") {
                        Surface(
                            shape = RoundedCornerShape(20.dp),
                            color = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                Text(
                                    stringResource(R.string.year_review_total_time),
                                    style = MaterialTheme.typography.labelLarge,
                                )
                                Text(
                                    DurationFormat.position(s.totalListenMs),
                                    style = MaterialTheme.typography.displaySmall.tabular(),
                                    fontWeight = FontWeight.Bold,
                                )
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    StatMini(stringResource(R.string.year_review_plays_label), s.totalPlays.toString())
                                    StatMini(stringResource(R.string.year_review_songs_label), s.uniqueSongs.toString())
                                    StatMini(stringResource(R.string.year_review_artists_label), s.uniqueArtists.toString())
                                    StatMini(stringResource(R.string.year_review_days_label), s.activeDays.toString())
                                }
                            }
                        }
                    }

                    if (s.topSongs.isNotEmpty()) {
                        item(key = "top_songs") {
                            ReviewCard(stringResource(R.string.year_review_top_songs)) {
                                s.topSongs.forEachIndexed { idx, (song, count) ->
                                    Row(
                                        Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    ) {
                                        Text(
                                            "${idx + 1}",
                                            style = MaterialTheme.typography.titleMedium.tabular(),
                                            color = MaterialTheme.colorScheme.primary,
                                        )
                                        AlbumArt(
                                            model = song.artworkPath,
                                            title = song.displayTitle(),
                                            modifier = Modifier.size(44.dp).clip(RoundedCornerShape(8.dp)),
                                        )
                                        Column(Modifier.weight(1f)) {
                                            Text(song.displayTitle(), style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            Text(displayArtist(song.artist), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                        Text(
                                            res.getQuantityString(R.plurals.year_review_play_count, count, count),
                                            style = MaterialTheme.typography.labelMedium.tabular(),
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (s.topArtists.isNotEmpty()) {
                        item(key = "top_artists") {
                            ReviewCard(stringResource(R.string.year_review_top_artists)) {
                                s.topArtists.forEachIndexed { idx, (artist, count) ->
                                    Row(
                                        Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    ) {
                                        Text("${idx + 1}", style = MaterialTheme.typography.titleMedium.tabular(), color = MaterialTheme.colorScheme.primary)
                                        Text(artist, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                        Text(
                                            res.getQuantityString(R.plurals.year_review_play_count, count, count),
                                            style = MaterialTheme.typography.labelMedium.tabular(),
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (s.topAlbum != null || s.peakHour != null) {
                        item(key = "highlights") {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                s.topAlbum?.let { (album, count) ->
                                    Surface(
                                        shape = RoundedCornerShape(16.dp),
                                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                        modifier = Modifier.weight(1f),
                                    ) {
                                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            Text(stringResource(R.string.year_review_top_album), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            Text(album, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                            Text(res.getQuantityString(R.plurals.year_review_play_count, count, count), style = MaterialTheme.typography.labelSmall.tabular(), color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                    }
                                }
                                s.peakHour?.let { hour ->
                                    Surface(
                                        shape = RoundedCornerShape(16.dp),
                                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                        modifier = Modifier.weight(1f),
                                    ) {
                                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            Text(stringResource(R.string.year_review_peak_hour), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            Spacer(Modifier.height(2.dp))
                                            Text(stringResource(R.string.year_review_hour_format, hour), style = MaterialTheme.typography.headlineSmall.tabular(), fontWeight = FontWeight.Bold)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StatMini(label: String, value: String) {
    Column {
        Text(value, style = MaterialTheme.typography.titleLarge.tabular(), fontWeight = FontWeight.Bold)
        Text(label, style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
private fun ReviewCard(title: String, content: @Composable () -> Unit) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(2.dp))
            content()
        }
    }
}
