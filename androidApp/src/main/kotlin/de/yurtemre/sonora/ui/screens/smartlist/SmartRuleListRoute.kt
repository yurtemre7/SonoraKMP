package de.yurtemre.sonora.ui.screens.smartlist

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.NavKey
import de.yurtemre.sonora.R
import de.yurtemre.sonora.shared.library.RuleContext
import de.yurtemre.sonora.shared.library.SmartPlaylist
import de.yurtemre.sonora.shared.library.SmartRules
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.repo.api.Clock
import de.yurtemre.sonora.shared.repo.api.LibraryRepository
import de.yurtemre.sonora.shared.repo.api.RatingsRepository
import de.yurtemre.sonora.shared.repo.api.SmartPlaylistRepository
import de.yurtemre.sonora.shared.repo.api.StatsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.koin.compose.koinInject

/** A rule-based list with its current matches; [list] is null once it has been deleted. */
data class SmartRuleListUi(val loaded: Boolean = false, val list: SmartPlaylist? = null, val songs: List<Song> = emptyList())

/** One row of the playlists tab: a rule-based list and how many songs match right now. */
data class SmartRuleItem(val list: SmartPlaylist, val count: Int)

/** Evaluates [SmartPlaylist]s live over the shared songs flow, the stats snapshot and the ratings. */
class SmartRuleEvaluator(
    private val library: LibraryRepository,
    private val stats: StatsRepository,
    private val ratings: RatingsRepository,
    private val smart: SmartPlaylistRepository,
    private val clock: Clock,
) {
    /** Re-emits when the library, stats, ratings or the lists change; [evaluate] runs on the caller's dispatcher. */
    fun <T> observe(evaluate: (lists: List<SmartPlaylist>, songs: List<Song>, ctx: RuleContext) -> T) =
        combine(smart.playlists, library.songs, stats.snapshot, ratings.ratings) { lists, songs, snap, rated ->
            val ctx = RuleContext(
                nowMs = clock.nowMs(),
                plays = { snap.songs[it]?.plays ?: 0 },
                lastPlayedMs = { snap.songs[it]?.lastPlayedAtMs },
                rating = { rated[it] ?: 0 },
            )
            evaluate(lists, songs, ctx)
        }.flowOn(Dispatchers.Default)
}

class SmartRuleListsViewModel(evaluator: SmartRuleEvaluator) : ViewModel() {
    /** Null until the first evaluation, so the tab can tell "loading" from "none yet". */
    val items: StateFlow<List<SmartRuleItem>?> = evaluator
        .observe { lists, songs, ctx -> lists.map { SmartRuleItem(it, SmartRules.count(it, songs, ctx)) } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
}

class SmartRuleListViewModel(id: String, evaluator: SmartRuleEvaluator) : ViewModel() {
    val ui: StateFlow<SmartRuleListUi> = evaluator
        .observe { lists, songs, ctx ->
            val list = lists.firstOrNull { it.id == id }
            SmartRuleListUi(true, list, list?.let { SmartRules.evaluate(it, songs, ctx) }.orEmpty())
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SmartRuleListUi())
}

@Composable
fun rememberSmartRuleEvaluator(): SmartRuleEvaluator {
    val library: LibraryRepository = koinInject()
    val stats: StatsRepository = koinInject()
    val ratings: RatingsRepository = koinInject()
    val smart: SmartPlaylistRepository = koinInject()
    val clock: Clock = koinInject()
    return remember(library, stats, ratings, smart, clock) { SmartRuleEvaluator(library, stats, ratings, smart, clock) }
}

/** A user-defined smart playlist: live matches for its rules, with an edit button for the rules. */
@Composable
fun SmartRuleListRoute(id: String, onBack: () -> Unit, onNavigate: (NavKey) -> Unit = {}) {
    val smart: SmartPlaylistRepository = koinInject()
    val evaluator = rememberSmartRuleEvaluator()
    val vm = viewModel(key = "smart_rules_$id") { SmartRuleListViewModel(id, evaluator) }
    val ui by vm.ui.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var editing by rememberSaveable { mutableStateOf(false) }

    // Deleted elsewhere (or never existed): leave instead of showing a nameless empty list.
    LaunchedEffect(ui.loaded, ui.list == null) { if (ui.loaded && ui.list == null) onBack() }

    SmartSongListScreen(
        title = ui.list?.name.orEmpty(),
        loaded = ui.loaded && ui.list != null,
        songs = ui.songs,
        emptyIcon = Icons.Rounded.AutoAwesome,
        emptySubtitle = stringResource(R.string.rules_empty_subtitle),
        onBack = onBack,
        onNavigate = onNavigate,
        extraActions = {
            IconButton(onClick = { editing = true }) { Icon(Icons.Rounded.Tune, stringResource(R.string.rules_edit)) }
        },
    )
    val list = ui.list
    if (editing && list != null) {
        SmartPlaylistEditorSheet(
            initial = list,
            onDismiss = { editing = false },
            onSave = { updated -> scope.launch { smart.save(updated) } },
        )
    }
}
