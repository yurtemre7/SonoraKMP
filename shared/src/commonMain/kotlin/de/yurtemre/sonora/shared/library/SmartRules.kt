package de.yurtemre.sonora.shared.library

import de.yurtemre.sonora.shared.model.Song
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.math.roundToInt

/** What a rule looks at. [ops] lists the operators the editor offers for the field, the first is the default. */
@Serializable
enum class RuleField(val ops: List<RuleOp>) {
    Artist(listOf(RuleOp.Is, RuleOp.Contains, RuleOp.IsNot)),
    Genre(listOf(RuleOp.Is, RuleOp.Contains, RuleOp.IsNot)),
    Format(listOf(RuleOp.Is, RuleOp.IsNot)),
    Year(listOf(RuleOp.Between)),
    Rating(listOf(RuleOp.AtLeast, RuleOp.AtMost)),
    PlayCount(listOf(RuleOp.AtLeast, RuleOp.AtMost)),
    SampleRate(listOf(RuleOp.AtLeast, RuleOp.AtMost)),
    LastPlayed(listOf(RuleOp.OlderThanDays, RuleOp.WithinDays)),
    Added(listOf(RuleOp.WithinDays, RuleOp.OlderThanDays)),
    Favorite(listOf(RuleOp.Is)),

    /** Estimated tempo (D-108): a range like [Year], either end open. Songs without a tempo never match. */
    Bpm(listOf(RuleOp.Between)),

    /** Estimated energy as a whole percent 0..100 (D-108). Songs not analysed never match. */
    Energy(listOf(RuleOp.AtLeast, RuleOp.AtMost)),
}

@Serializable
enum class RuleOp { Is, IsNot, Contains, Between, AtLeast, AtMost, OlderThanDays, WithinDays }

/**
 * One condition. [value] (and [value2], the upper bound of [RuleOp.Between]) are kept as text so the editor can hold
 * half-typed input; [SmartRules.isValid] says whether a rule can be evaluated.
 * Values: text for artist/genre/format, whole numbers elsewhere (BPM: a range in value / value2 like year; energy:
 * percent), `true`/`false` for favourite.
 */
@Serializable
data class SmartRule(
    val field: RuleField,
    val op: RuleOp,
    val value: String = "",
    val value2: String = "",
)

/** A user-defined list: the songs matching [rules] (all of them when [matchAll], otherwise any of them). */
@Serializable
data class SmartPlaylist(
    val id: String,
    val name: String,
    val matchAll: Boolean = true,
    val rules: List<SmartRule> = emptyList(),
    val createdAtMs: Long = 0L,
)

/** Per-song facts a rule needs besides the [Song] itself. [nowMs] is the evaluation instant. */
class RuleContext(
    val nowMs: Long,
    val plays: (Long) -> Int = { 0 },
    val lastPlayedMs: (Long) -> Long? = { null },
    /** 0 = unrated, 1..5 stars. */
    val rating: (Long) -> Int = { 0 },
)

/** Pure evaluation of [SmartPlaylist] rules over the library. */
object SmartRules {
    const val MAX_RATING = 5
    const val MAX_ENERGY_PERCENT = 100
    private const val DAY_MS = 24L * 60 * 60 * 1000

    private val titleThenId: Comparator<Song> = compareBy<Song>({ it.titleLower }, { it.artistLower }, { it.id })

    private val Song.addedMs: Long get() = dateAddedMs?.takeIf { it > 0 } ?: lastModifiedMs?.takeIf { it > 0 }
        ?: 0L

    /** Whether [rule] has an operator its field supports and a usable value. */
    fun isValid(rule: SmartRule): Boolean {
        if (rule.op !in rule.field.ops) return false
        val v = rule.value.trim()
        return when (rule.field) {
            RuleField.Artist, RuleField.Genre, RuleField.Format -> v.isNotEmpty()
            RuleField.Year, RuleField.Bpm -> {
                val lo = rule.value.trim().toIntOrNull()
                val hi = rule.value2.trim().toIntOrNull()
                val loOk = rule.value.isBlank() || lo != null
                val hiOk = rule.value2.isBlank() || hi != null
                loOk && hiOk && (lo != null || hi != null) && (lo == null || hi == null || lo <= hi)
            }
            RuleField.Rating -> v.toIntOrNull()?.let { it in 0..MAX_RATING } == true
            RuleField.PlayCount, RuleField.SampleRate, RuleField.LastPlayed, RuleField.Added ->
                v.toLongOrNull()?.let { it >= 0 } == true
            RuleField.Energy -> v.toIntOrNull()?.let { it in 0..MAX_ENERGY_PERCENT } == true
            RuleField.Favorite -> v == "true" || v == "false"
        }
    }

    fun isValid(list: SmartPlaylist): Boolean = list.rules.isNotEmpty() && list.rules.all { isValid(it) }

    fun matches(song: Song, rule: SmartRule, ctx: RuleContext): Boolean {
        if (!isValid(rule)) return false
        val v = rule.value.trim()
        return when (rule.field) {
            RuleField.Artist -> {
                val names = (listOfNotNull(song.albumArtist?.takeIf { it.isNotBlank() }) + song.artist +
                    ArtistParser.parse(song.artist)).map { it.trim().lowercase() }
                text(rule.op, v) { names.any(it) }
            }
            RuleField.Genre -> {
                // The whole tag, and the genres the app splits it into (as the artist rule does).
                val genres = (listOfNotNull(song.genre) + GenreGrouper.parse(song.genre)).map { it.trim().lowercase() }
                text(rule.op, v) { genres.any(it) }
            }
            RuleField.Format -> {
                val fmt = song.format?.trim()?.trimStart('.')?.lowercase()
                val want = v.trimStart('.').lowercase()
                when (rule.op) {
                    RuleOp.Is -> fmt == want
                    else -> fmt != want
                }
            }
            RuleField.Year -> {
                val y = song.year?.takeIf { it > 0 } ?: return false
                val lo = rule.value.trim().toIntOrNull()
                val hi = rule.value2.trim().toIntOrNull()
                (lo == null || y >= lo) && (hi == null || y <= hi)
            }
            RuleField.Bpm -> {
                val bpm = song.analysis.bpm?.roundToInt() ?: return false
                val lo = rule.value.trim().toIntOrNull()
                val hi = rule.value2.trim().toIntOrNull()
                (lo == null || bpm >= lo) && (hi == null || bpm <= hi)
            }
            RuleField.Energy -> {
                val energy = song.analysis.energy ?: return false
                compare(rule.op, (energy * 100.0).roundToInt().toLong(), v.toLong())
            }
            RuleField.Rating -> compare(rule.op, ctx.rating(song.id).toLong(), v.toLong())
            RuleField.PlayCount -> compare(rule.op, ctx.plays(song.id).toLong(), v.toLong())
            RuleField.SampleRate -> {
                val sr = song.sampleRate?.takeIf { it > 0 } ?: return false
                compare(rule.op, sr.toLong(), v.toLong())
            }
            // Never played counts as "older than N days"; it is never "within".
            RuleField.LastPlayed -> days(rule.op, ctx.lastPlayedMs(song.id)?.takeIf { it > 0 }, v.toLong(), ctx.nowMs, unknown = true)
            // Songs with no known date are in neither bucket.
            RuleField.Added -> days(rule.op, song.addedMs.takeIf { it > 0 }, v.toLong(), ctx.nowMs, unknown = false)
            RuleField.Favorite -> song.isFavorite == (v == "true")
        }
    }

    /** Songs satisfying [list], in title order. Invalid rules are skipped; no valid rule means no songs. */
    fun evaluate(list: SmartPlaylist, songs: List<Song>, ctx: RuleContext): List<Song> {
        val rules = list.rules.filter { isValid(it) }
        if (rules.isEmpty()) return emptyList()
        return songs.filter { song ->
            if (list.matchAll) rules.all { matches(song, it, ctx) } else rules.any { matches(song, it, ctx) }
        }.sortedWith(titleThenId)
    }

    /** Live count for the playlists tab (same semantics as [evaluate]). */
    fun count(list: SmartPlaylist, songs: List<Song>, ctx: RuleContext): Int = evaluate(list, songs, ctx).size

    private fun text(op: RuleOp, want: String, anyName: ((String) -> Boolean) -> Boolean): Boolean {
        val w = want.lowercase()
        return when (op) {
            RuleOp.Is -> anyName { it == w }
            RuleOp.Contains -> anyName { it.contains(w) }
            else -> !anyName { it == w } // IsNot
        }
    }

    private fun compare(op: RuleOp, actual: Long, wanted: Long): Boolean = when (op) {
        RuleOp.AtLeast -> actual >= wanted
        else -> actual <= wanted // AtMost
    }

    /** [at] = the instant being tested (null = unknown), [days] = N; [unknown] is the answer for "older than" when [at] is null. */
    private fun days(op: RuleOp, at: Long?, days: Long, nowMs: Long, unknown: Boolean): Boolean {
        val cutoff = nowMs - days * DAY_MS
        return when (op) {
            RuleOp.WithinDays -> at != null && at >= cutoff
            else -> if (at == null) unknown else at < cutoff // OlderThanDays
        }
    }
}

/** JSON for the `rules_json` column; tolerant of unknown keys and values so a newer file never breaks the list. */
object SmartRulesJson {
    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }

    fun encode(rules: List<SmartRule>): String = json.encodeToString(kotlinx.serialization.builtins.ListSerializer(SmartRule.serializer()), rules)

    /** Undecodable input gives an empty list (the playlist then matches nothing instead of crashing). */
    fun decode(text: String): List<SmartRule> = runCatching {
        json.decodeFromString(kotlinx.serialization.builtins.ListSerializer(SmartRule.serializer()), text)
    }.getOrDefault(emptyList())
}
