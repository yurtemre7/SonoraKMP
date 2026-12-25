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

    fun matches(song: Song, rule: SmartRule, ctx: RuleContext): Boolean = isValid(rule) && Matcher(rule, ctx).matches(song)

    /** Songs satisfying [list], in title order. Invalid rules are skipped; no valid rule means no songs. */
    fun evaluate(list: SmartPlaylist, songs: List<Song>, ctx: RuleContext): List<Song> {
        val test = test(list, ctx) ?: return emptyList()
        return songs.filter(test).sortedWith(titleThenId)
    }

    /** Live count for the playlists tab (same semantics as [evaluate]). */
    fun count(list: SmartPlaylist, songs: List<Song>, ctx: RuleContext): Int =
        test(list, ctx)?.let { songs.count(it) } ?: 0

    /** The valid rules of [list] as one test; null when there is none. */
    private fun test(list: SmartPlaylist, ctx: RuleContext): ((Song) -> Boolean)? {
        val rules = list.rules.filter { isValid(it) }.map { Matcher(it, ctx) }
        return when {
            rules.isEmpty() -> null
            list.matchAll -> { song -> rules.all { it.matches(song) } }
            else -> { song -> rules.any { it.matches(song) } }
        }
    }

    /** One valid [rule]: its text and numbers are read once here, not again for every song. */
    private class Matcher(private val rule: SmartRule, private val ctx: RuleContext) {
        private val op = rule.op
        private val text = rule.value.trim().let { if (rule.field == RuleField.Format) it.trimStart('.') else it }.lowercase()
        private val number = rule.value.trim().toLongOrNull() ?: 0L
        private val from = rule.value.trim().toIntOrNull() ?: Int.MIN_VALUE
        private val to = rule.value2.trim().toIntOrNull() ?: Int.MAX_VALUE
        private val cutoffMs = ctx.nowMs - number * DAY_MS

        fun matches(song: Song): Boolean = when (rule.field) {
            RuleField.Artist -> {
                val hit = isHit(song.albumArtist?.takeIf { it.isNotBlank() }) || isHit(song.artist) ||
                    ArtistParser.parse(song.artist).any { isHit(it) }
                hit != (op == RuleOp.IsNot)
            }
            RuleField.Genre -> {
                // The whole tag, and the genres the app splits it into (as the artist rule does).
                val hit = isHit(song.genre) || GenreGrouper.parse(song.genre).any { isHit(it) }
                hit != (op == RuleOp.IsNot)
            }
            RuleField.Format -> (song.format?.trim()?.trimStart('.')?.lowercase() == text) == (op == RuleOp.Is)
            RuleField.Year -> song.year?.let { it > 0 && it in from..to } == true
            RuleField.Bpm -> song.analysis.bpm?.let { it.roundToInt() in from..to } == true
            RuleField.Energy -> song.analysis.energy?.let { compare((it * 100.0).roundToInt().toLong()) } == true
            RuleField.Rating -> compare(ctx.rating(song.id).toLong())
            RuleField.PlayCount -> compare(ctx.plays(song.id).toLong())
            RuleField.SampleRate -> song.sampleRate?.let { it > 0 && compare(it.toLong()) } == true
            // Never played counts as "older than N days"; it is never "within".
            RuleField.LastPlayed -> days(ctx.lastPlayedMs(song.id)?.takeIf { it > 0 }, unknown = true)
            // Songs with no known date are in neither bucket.
            RuleField.Added -> days(song.addedMs.takeIf { it > 0 }, unknown = false)
            RuleField.Favorite -> song.isFavorite == (text == "true")
        }

        /** Whether [name] contains or is the wanted text; [RuleOp.IsNot] is a hit turned around. */
        private fun isHit(name: String?): Boolean {
            val n = name?.trim()?.lowercase() ?: return false
            return if (op == RuleOp.Contains) n.contains(text) else n == text
        }

        private fun compare(actual: Long): Boolean = if (op == RuleOp.AtLeast) actual >= number else actual <= number

        /** [at] = the instant being tested (null = unknown); [unknown] is the answer for "older than" when it is null. */
        private fun days(at: Long?, unknown: Boolean): Boolean =
            if (op == RuleOp.WithinDays) at != null && at >= cutoffMs else if (at == null) unknown else at < cutoffMs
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
