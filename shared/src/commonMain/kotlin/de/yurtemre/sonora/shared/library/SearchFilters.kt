package de.yurtemre.sonora.shared.library

import de.yurtemre.sonora.shared.model.Song

/** Instant quick-filter chips available in Home search. */
enum class SearchQuickFilter {
    Favorites,
    Lossless,
    HasLyrics,
    NeverPlayed,
}

/** Pure helpers for local-only recent search history (never synced or backed up). */
object SearchHistory {
    const val MAX_ITEMS: Int = 10

    fun record(history: List<String>, rawQuery: String, limit: Int = MAX_ITEMS): List<String> {
        val q = rawQuery.trim()
        if (q.isEmpty()) return history
        val filtered = history.filterNot { it.equals(q, ignoreCase = true) }
        return (listOf(q) + filtered).take(limit.coerceAtLeast(1))
    }

    fun remove(history: List<String>, query: String): List<String> =
        history.filterNot { it.equals(query, ignoreCase = true) }

    fun serialize(history: List<String>): String =
        history.map { it.replace("\n", " ").trim() }.filter { it.isNotEmpty() }.joinToString("\n")

    fun parse(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return emptyList()
        return raw.lines().map { it.trim() }.filter { it.isNotEmpty() }.distinctBy { it.lowercase() }.take(MAX_ITEMS)
    }
}

/** Pure quick-filter predicate logic for search results. */
object SearchFilters {
    private val LOSSLESS_EXTENSIONS = setOf("flac", "alac", "wav", "aiff", "aif", "dsf", "dff")

    fun isLossless(song: Song): Boolean {
        val ext = song.filePath.substringAfterLast('.', "").lowercase()
        return ext in LOSSLESS_EXTENSIONS
    }

    fun apply(
        songs: List<Song>,
        active: Set<SearchQuickFilter>,
        favoriteIds: Set<Long>,
        playedSongIds: Set<Long>,
    ): List<Song> {
        if (active.isEmpty()) return songs
        return songs.filter { song ->
            (SearchQuickFilter.Favorites !in active || song.id in favoriteIds) &&
                (SearchQuickFilter.Lossless !in active || isLossless(song)) &&
                (SearchQuickFilter.HasLyrics !in active || song.hasLyrics) &&
                (SearchQuickFilter.NeverPlayed !in active || song.id !in playedSongIds)
        }
    }
}
