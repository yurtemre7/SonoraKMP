package de.yurtemre.sonora.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import de.yurtemre.sonora.shared.library.SearchMatcher
import de.yurtemre.sonora.ui.screens.home.dashboard.SEARCH_DEBOUNCE_MS
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.mapLatest

/**
 * A picker's search (LIB-13, the same matcher as the Home search): each new [source] is turned into a
 * [SearchMatcher] by [prepare], which folds every item once, and [query] is matched against it. A non-blank query
 * waits [SEARCH_DEBOUNCE_MS]; a blank one and a new source apply at once. A newer query or source cancels the search
 * in flight, so a stale result never replaces a newer one.
 */
@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
internal fun <S, T> pickerSearchFlow(source: Flow<S>, query: Flow<String>, prepare: (S) -> SearchMatcher<T>): Flow<List<T>> {
    // Sources are snapshotFlows / StateFlows, which already skip equal values.
    val matchers = source.mapLatest { prepare(it) }
    val debounced = query.debounce { if (it.isBlank()) 0L else SEARCH_DEBOUNCE_MS }.distinctUntilChanged()
    return combine(matchers, debounced) { m, q -> m to q }.mapLatest { (m, q) -> m.searchCancellable(q) }
}

/**
 * [pickerSearchFlow] for a composable: folding and matching run on [Dispatchers.Default], not in composition. Null
 * until the first result, so a picker can tell "still loading" from "no matches"; afterwards it keeps showing the
 * previous results while a newer query is being matched. A null [source] (not loaded yet) is waited for.
 */
@Composable
internal fun <S : Any, T> rememberPickerSearch(source: S?, query: String, prepare: (S) -> SearchMatcher<T>): List<T>? {
    val currentSource = rememberUpdatedState(source)
    val currentQuery = rememberUpdatedState(query)
    val currentPrepare = rememberUpdatedState(prepare)
    return produceState<List<T>?>(null) {
        pickerSearchFlow(snapshotFlow { currentSource.value }.filterNotNull(), snapshotFlow { currentQuery.value }) { currentPrepare.value(it) }
            .flowOn(Dispatchers.Default)
            .collect { value = it }
    }.value
}
