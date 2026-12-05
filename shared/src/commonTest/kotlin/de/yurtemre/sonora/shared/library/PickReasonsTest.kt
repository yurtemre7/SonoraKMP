package de.yurtemre.sonora.shared.library

import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.repo.api.SlotPlays
import de.yurtemre.sonora.shared.repo.api.SongStats
import de.yurtemre.sonora.shared.repo.api.StatsSnapshot
import kotlinx.datetime.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PickReasonsTest {
    private val day = 24L * 60 * 60 * 1000
    // 2024-01-01T12:00:00Z: afternoon in UTC
    private val now = 1_704_110_400_000L
    private val utc = TimeZone.UTC

    private fun song(id: Long, artist: String = "A$id", album: String = "B$id", fav: Boolean = false, added: Long? = null) =
        Song(id, "T$id", artist, album, 1000, "/m/$id.mp3", dateAddedMs = added, isFavorite = fav)

    private fun snap(vararg e: Pair<Long, SongStats>) = StatsSnapshot(songs = mapOf(*e))
    private fun why(s: Song, st: StatsSnapshot, lib: List<Song> = listOf(s)) = PickReasons.explain(s, lib, st, now, utc)

    @Test fun favouriteNotPlayedForMonths() {
        val s = song(1, fav = true)
        val r = why(s, snap(1L to SongStats(plays = 4, lastPlayedAtMs = now - 95 * day)))
        assertEquals(PickReason(PickReason.Kind.FavouriteNotPlayedSince, count = 3), r)
    }

    @Test fun favouritePlayedRecentlyIsNotFlagged() {
        val s = song(1, fav = true)
        assertNull(why(s, snap(1L to SongStats(plays = 2, lastPlayedAtMs = now - 10 * day))))
    }

    @Test fun favouriteNeverPlayed() {
        assertEquals(PickReason.Kind.FavouriteNeverPlayed, why(song(1, fav = true), snap())?.kind)
    }

    @Test fun frequentlyPlayedAtThisTime() {
        val s = song(1)
        val st = SongStats(plays = 6, lastPlayedAtMs = now - 20 * day, slotPlays = SlotPlays(afternoon = 4, night = 1))
        assertEquals(PickReason(PickReason.Kind.FrequentlyPlayedAtThisTime, slot = TimeOfDayMix.Slot.Afternoon), why(s, snap(1L to st)))
    }

    @Test fun slotReasonNeedsThisSlotToBeTheBest() {
        val s = song(1)
        val st = SongStats(plays = 8, lastPlayedAtMs = now - 20 * day, slotPlays = SlotPlays(afternoon = 3, night = 5))
        assertEquals(PickReason(PickReason.Kind.PlayedOften, count = 8), why(s, snap(1L to st)))
    }

    @Test fun sameArtistAsRecent() {
        val pick = song(1, artist = "Aurora")
        val played = song(2, artist = "aurora")
        val st = snap(1L to SongStats(plays = 2, lastPlayedAtMs = now - 40 * day), 2L to SongStats(plays = 1, lastPlayedAtMs = now - day))
        assertEquals(PickReason(PickReason.Kind.SameArtistAsRecent, name = "Aurora"), why(pick, st, listOf(pick, played)))
    }

    @Test fun sameArtistIgnoresOldPlaysAndUnknownArtist() {
        val pick = song(1, artist = "Aurora")
        val old = song(2, artist = "Aurora")
        assertNull(why(pick, snap(1L to SongStats(plays = 2), 2L to SongStats(plays = 1, lastPlayedAtMs = now - 10 * day)), listOf(pick, old)))
        val u1 = song(3, artist = "Unknown Artist")
        val u2 = song(4, artist = "Unknown Artist")
        assertNull(why(u1, snap(3L to SongStats(plays = 2), 4L to SongStats(plays = 1, lastPlayedAtMs = now - day)), listOf(u1, u2)))
    }

    @Test fun sameAlbumAsRecent() {
        val pick = song(1, album = "Sleeve")
        val played = song(2, album = "Sleeve")
        val st = snap(1L to SongStats(plays = 2), 2L to SongStats(plays = 1, lastPlayedAtMs = now - day))
        assertEquals(PickReason(PickReason.Kind.SameAlbumAsRecent, name = "Sleeve"), why(pick, st, listOf(pick, played)))
    }

    @Test fun newlyAdded() {
        val r = why(song(1, added = now - 2 * day - 1), snap(1L to SongStats(plays = 1)))
        assertEquals(PickReason(PickReason.Kind.NewlyAdded, count = 3), r)
    }

    @Test fun neverPlayedAndNoReason() {
        assertEquals(PickReason.Kind.NeverPlayed, why(song(1), snap())?.kind)
        assertNull(why(song(1), snap(1L to SongStats(plays = 2, lastPlayedAtMs = now - 10 * day))))
    }

    @Test fun explainAllOmitsSongsWithoutReason() {
        val a = song(1)
        val b = song(2)
        val m = PickReasons.explainAll(listOf(a, b), listOf(a, b), snap(2L to SongStats(plays = 2, lastPlayedAtMs = now - 10 * day)), now, utc)
        assertEquals(setOf(1L), m.keys)
    }
}
