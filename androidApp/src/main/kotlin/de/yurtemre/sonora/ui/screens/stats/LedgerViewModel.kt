package de.yurtemre.sonora.ui.screens.stats

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import de.yurtemre.sonora.files.FileFingerprint
import de.yurtemre.sonora.shared.library.CollectorsLedger
import de.yurtemre.sonora.shared.library.LedgerReport
import de.yurtemre.sonora.shared.repo.api.LibraryRepository
import de.yurtemre.sonora.shared.settings.SettingsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class LedgerUi(val loaded: Boolean = false, val report: LedgerReport? = null)

/**
 * Collector's ledger. The scan runs on [Dispatchers.IO] only while the screen collects [ui]
 * (`WhileSubscribed`), so there is no background work; ignoring a finding only re-filters the last scan.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class LedgerViewModel(
    library: LibraryRepository,
    private val settings: SettingsRepository,
) : ViewModel() {
    private val scan = combine(library.songs, library.allSongs, ::Pair)
        .mapLatest { (songs, files) -> CollectorsLedger.scan(songs, FileFingerprint.hashSameSizeCandidates(files), files) }
        .flowOn(Dispatchers.IO)

    val ui: StateFlow<LedgerUi> = combine(
        scan, settings.settings.map { it.ledgerIgnored }.distinctUntilChanged(),
    ) { s, ignored -> LedgerUi(loaded = true, report = s.visible(ignored)) }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LedgerUi())

    fun ignore(key: String) { viewModelScope.launch { settings.addLedgerIgnored(key) } }
    fun restoreIgnored() { viewModelScope.launch { settings.clearLedgerIgnored() } }
}
