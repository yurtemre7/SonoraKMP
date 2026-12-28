package de.yurtemre.sonora.ui.screens.stats

import androidx.appcompat.app.AppCompatDelegate
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.repo.api.LibraryRepository
import de.yurtemre.sonora.shared.repo.api.PlayEventRecord
import de.yurtemre.sonora.shared.repo.api.StatsRepository
import de.yurtemre.sonora.shared.settings.SettingsRepository
import de.yurtemre.sonora.shared.stats.DiaryExport
import de.yurtemre.sonora.shared.stats.DiaryExportRow
import de.yurtemre.sonora.shared.stats.ListeningDiary
import de.yurtemre.sonora.shared.stats.PlayEndReason
import de.yurtemre.sonora.shared.stats.PlayEventRetention
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import java.io.OutputStream
import java.time.temporal.WeekFields
import java.util.Locale

data class DiaryPlayUi(val id: Long, val startedAtMs: Long, val playedMs: Long, val reason: PlayEndReason?, val song: Song?)

data class DiaryTopSong(val song: Song?, val plays: Int)

/** One earlier year's entry of "On this day". */
data class OnThisDayUi(val date: LocalDate, val plays: Int, val top: List<DiaryTopSong>)

data class DiaryUi(
    val loaded: Boolean = false,
    val today: LocalDate? = null,
    val year: Int = 0,
    val firstYear: Int = 0,
    val grid: ListeningDiary.HeatGrid? = null,
    val streaks: ListeningDiary.Streaks = ListeningDiary.Streaks(0, 0),
    val selected: LocalDate? = null,
    val dayPlays: List<DiaryPlayUi> = emptyList(),
    val onThisDay: List<OnThisDayUi> = emptyList(),
    val retentionMonths: Int = 12,
    val earliestMs: Long? = null,
    val hasAnyPlays: Boolean = false,
)

enum class DiaryExportFormat(val mime: String, val extension: String) {
    Csv("text/csv", "csv"),
    Json("application/json", "json"),
}

/** Listening diary: all aggregation runs off the main thread on bounded DAO queries (`play_events`, Room v5). */
@OptIn(ExperimentalCoroutinesApi::class)
class DiaryViewModel(
    private val library: LibraryRepository,
    private val stats: StatsRepository,
    private val settings: SettingsRepository,
    private val nowMs: () -> Long = System::currentTimeMillis,
    private val zone: () -> TimeZone = { TimeZone.currentSystemDefault() },
    private val weekStart: () -> DayOfWeek = {
        val locale = AppCompatDelegate.getApplicationLocales().get(0) ?: Locale.getDefault()
        DayOfWeek.valueOf(WeekFields.of(locale).firstDayOfWeek.name)
    },
) : ViewModel() {
    private val year = MutableStateFlow<Int?>(null)
    private val selected = MutableStateFlow<LocalDate?>(null)

    private data class Inputs(val perDay: Map<LocalDate, Int>, val year: Int?, val selected: LocalDate?, val retention: Int)

    private class Base(
        val today: LocalDate, val year: Int, val firstYear: Int, val grid: ListeningDiary.HeatGrid,
        val streaks: ListeningDiary.Streaks, val selected: LocalDate, val dayEvents: List<PlayEventRecord>,
        val onThisDay: List<Pair<LocalDate, List<PlayEventRecord>>>, val retentionMonths: Int,
        val earliestMs: Long?, val hasAny: Boolean,
    )

    private val perDay = stats.observePlayEventStarts()
        .map { starts -> ListeningDiary.playsPerDay(starts, zone()) }
        .flowOn(Dispatchers.Default)

    val ui: StateFlow<DiaryUi> = combine(
        perDay, year, selected, settings.settings.map { it.playEventRetentionMonths },
    ) { days, y, sel, retention -> Inputs(days, y, sel, retention) }
        .mapLatest { (perDayCounts, y, sel, retention) ->
            val tz = zone()
            val today = ListeningDiary.dayOf(nowMs(), tz)
            val shownYear = y ?: today.year
            val date = sel ?: today
            val earliest = stats.earliestPlayEventMs()
            val (from, to) = ListeningDiary.dayBoundsMs(date, tz)
            val firstYear = ListeningDiary.earliestYear(earliest, tz, today.year)
            Base(
                today = today,
                year = shownYear.coerceIn(firstYear, today.year),
                firstYear = firstYear,
                grid = ListeningDiary.heatGrid(perDayCounts, shownYear.coerceIn(firstYear, today.year), weekStart()),
                streaks = ListeningDiary.streaks(perDayCounts.keys, today),
                selected = date,
                dayEvents = stats.playEventsBetween(from, to),
                onThisDay = ListeningDiary.onThisDayDates(date, firstYear).map { d ->
                    val (f, t) = ListeningDiary.dayBoundsMs(d, tz)
                    d to stats.playEventsBetween(f, t)
                }.filter { it.second.isNotEmpty() },
                retentionMonths = retention,
                earliestMs = earliest,
                hasAny = perDayCounts.isNotEmpty(),
            )
        }
        .combine(library.allSongs) { b, songs ->
            val byId = songs.associateBy { it.id }
            DiaryUi(
                loaded = true, today = b.today, year = b.year, firstYear = b.firstYear, grid = b.grid, streaks = b.streaks,
                selected = b.selected,
                dayPlays = b.dayEvents.map { DiaryPlayUi(it.id, it.startedAtMs, it.playedMs, PlayEndReason.fromCode(it.reason), byId[it.songId]) },
                onThisDay = b.onThisDay.mapNotNull { (d, events) ->
                    val plays = ListeningDiary.plays(events) { byId[it]?.durationMs }.ifEmpty { return@mapNotNull null }
                    OnThisDayUi(d, plays.size, ListeningDiary.topSongs(plays, 3).map { DiaryTopSong(byId[it.songId], it.plays) })
                },
                retentionMonths = b.retentionMonths, earliestMs = b.earliestMs, hasAnyPlays = b.hasAny,
            )
        }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DiaryUi())

    fun selectYear(y: Int) { year.value = y }

    fun selectDate(d: LocalDate) {
        selected.value = d
        year.update { d.year }
    }

    /** Deletes the plays that started on [date] (local day). Totals in Statistics are separate counters and stay. */
    fun forgetDay(date: LocalDate) {
        viewModelScope.launch {
            val (from, to) = ListeningDiary.dayBoundsMs(date, zone())
            stats.deletePlayEventsBetween(from, to)
        }
    }

    /** True when picking [months] would delete stored events right now. */
    fun wouldPrune(months: Int): Boolean {
        val cutoff = PlayEventRetention.cutoffMs(nowMs(), months, zone()) ?: return false
        return ui.value.earliestMs?.let { it < cutoff } == true
    }

    fun setRetention(months: Int) {
        viewModelScope.launch {
            settings.setPlayEventRetentionMonths(months)
            PlayEventRetention.cutoffMs(nowMs(), months, zone())?.let { stats.prunePlayEvents(it) }
        }
    }

    /**
     * Streams every stored play to [out] as CSV or JSON, 1000 rows per query. Local only; the caller opened [out]
     * from a document the user picked. Returns the number of rows written.
     */
    suspend fun export(out: OutputStream, format: DiaryExportFormat): Int = withContext(Dispatchers.IO) {
        val byId = library.allSongs.first().associateBy { it.id }
        val tz = zone()
        var rows = 0
        out.bufferedWriter(Charsets.UTF_8).use { w ->
            if (format == DiaryExportFormat.Csv) w.write(DiaryExport.CSV_HEADER + "\n") else w.write("[")
            var after = 0L
            while (true) {
                val page = stats.playEventsAfter(after, EXPORT_PAGE)
                if (page.isEmpty()) break
                for (e in page) {
                    val s = byId[e.songId]
                    val row = DiaryExportRow(
                        e.startedAtMs, e.playedMs, DiaryExport.reasonName(e.reason), e.songId,
                        s?.title.orEmpty(), s?.artist.orEmpty(), s?.album.orEmpty(),
                    )
                    if (format == DiaryExportFormat.Csv) w.write(DiaryExport.csvLine(row, tz) + "\n")
                    else w.write((if (rows == 0) "\n" else ",\n") + DiaryExport.jsonObject(row, tz))
                    rows++
                }
                after = page.last().id
            }
            if (format == DiaryExportFormat.Json) w.write("\n]\n")
        }
        rows
    }

    private companion object { const val EXPORT_PAGE = 1_000 }
}
