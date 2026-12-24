package de.yurtemre.sonora.shared.library

import de.yurtemre.sonora.shared.model.Song
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DuplicatePickerTest {
    private fun copy(
        id: Long,
        path: String = "/music/$id.mp3",
        format: String? = null,
        bitrate: Int? = null,
        sampleRate: Int? = null,
        fileSize: Long? = null,
    ): Song = song(id, "Track", "Artist", "Album", 180_000).copy(
        filePath = path,
        format = format,
        bitrate = bitrate,
        sampleRate = sampleRate,
        fileSize = fileSize,
    )

    @Test fun isLosslessRecognizesKnownFormatsCaseInsensitively() {
        for (fmt in listOf("flac", "FLAC", "Alac", "wav", "AIFF", "aif", "AIF", "aifc", "PCM", "ape", "wv", "dsf", "dff", " .Flac ")) {
            assertTrue(DuplicatePicker.isLossless(fmt), "Expected lossless: $fmt")
        }
        for (fmt in listOf("mp3", "aac", "ogg", "opus", "m4a", "", "  ", null)) {
            assertFalse(DuplicatePicker.isLossless(fmt), "Expected lossy/unknown: $fmt")
        }
    }

    @Test fun losslessBeatsLossyRegardlessOfBitrateOrSize() {
        val mp3 = copy(1, "/m/a.mp3", format = "mp3", bitrate = 320_000, sampleRate = 48_000, fileSize = 20_000_000L)
        val flac = copy(2, "/m/z.flac", format = "flac", bitrate = 128_000, sampleRate = 44_100, fileSize = 5_000_000L)

        assertEquals(listOf(2L, 1L), DuplicatePicker.sortedBestFirst(listOf(mp3, flac)).map { it.id })
        assertEquals(2L, DuplicatePicker.recommendedKeep(listOf(mp3, flac))?.id)
    }

    @Test fun aifCopyIsKeptOverLossyCopy() {
        // ".aif" is the common AIFF extension; with no bitrate on the lossless copy (as MediaStore rows can
        // leave it), it must still win the lossless tier instead of being pre-selected for deletion.
        val mp3 = copy(1, "/m/track.mp3", format = "mp3", bitrate = 320_000, sampleRate = 48_000, fileSize = 8_000_000L)
        val aif = copy(2, "/m/track.aif", format = "aif", bitrate = null, sampleRate = 44_100, fileSize = 30_000_000L)

        assertEquals(2L, DuplicatePicker.recommendedKeep(listOf(mp3, aif))?.id)
        assertEquals(setOf(1L), DuplicatePicker.defaultDeleteIds(listOf(mp3, aif)))
    }

    @Test fun higherBitrateWinsWithinSameTierIncludingMixedUnits() {
        val low = copy(1, "/m/1.mp3", format = "mp3", bitrate = 128_000)
        val mid = copy(2, "/m/2.mp3", format = "mp3", bitrate = 256)
        val high = copy(3, "/m/3.mp3", format = "mp3", bitrate = 320_000)
        val unknown = copy(4, "/m/4.mp3", format = "mp3", bitrate = null)

        assertEquals(
            listOf(3L, 2L, 1L, 4L),
            DuplicatePicker.sortedBestFirst(listOf(unknown, low, high, mid)).map { it.id },
        )
    }

    @Test fun sampleRateAndFileSizeAndPathBreakTies() {
        val lowSr = copy(1, "/m/a.flac", format = "flac", bitrate = 1000, sampleRate = 44_100, fileSize = 50_000_000L)
        val highSrSmall = copy(2, "/m/c.flac", format = "flac", bitrate = 1000, sampleRate = 96_000, fileSize = 30_000_000L)
        val highSrLargeB = copy(3, "/m/b.flac", format = "flac", bitrate = 1000, sampleRate = 96_000, fileSize = 40_000_000L)
        val highSrLargeA = copy(4, "/m/a_dup.flac", format = "flac", bitrate = 1000, sampleRate = 96_000, fileSize = 40_000_000L)

        assertEquals(
            listOf(4L, 3L, 2L, 1L),
            DuplicatePicker.sortedBestFirst(listOf(lowSr, highSrSmall, highSrLargeB, highSrLargeA)).map { it.id },
        )
    }

    @Test fun fallsBackToFileExtensionWhenFormatIsNull() {
        val mp3 = copy(1, "/m/track.mp3", format = null, bitrate = 320_000)
        val flac = copy(2, "/m/track.flac", format = null, bitrate = 320_000)

        assertEquals(2L, DuplicatePicker.recommendedKeep(listOf(mp3, flac))?.id)
    }

    @Test fun defaultDeleteIdsKeepsBestCopyAndHandlesSmallLists() {
        assertNull(DuplicatePicker.recommendedKeep(emptyList()))
        assertEquals(emptySet(), DuplicatePicker.defaultDeleteIds(emptyList()))
        assertEquals(emptySet(), DuplicatePicker.defaultDeleteIds(listOf(copy(1))))

        val low = copy(1, "/m/1.mp3", format = "mp3", bitrate = 128)
        val best = copy(2, "/m/2.flac", format = "flac", bitrate = 900)
        val mid = copy(3, "/m/3.mp3", format = "mp3", bitrate = 320)

        assertEquals(setOf(1L, 3L), DuplicatePicker.defaultDeleteIds(listOf(low, best, mid)))
    }

    @Test fun bulkDefaultSelectsLowerQualityCopiesOfEveryGroup() {
        val groupA = listOf(
            copy(1, "/m/a.mp3", format = "mp3", bitrate = 128),
            copy(2, "/sync/a.flac", format = "flac", bitrate = 900),
        )
        val groupB = listOf(
            copy(3, "/m/b.mp3", format = "mp3", bitrate = 320),
            copy(4, "/sync/b.mp3", format = "mp3", bitrate = 128),
            copy(5, "/sync2/b.mp3", format = "mp3", bitrate = 192),
        )

        assertEquals(setOf(1L, 4L, 5L), DuplicatePicker.bulkDefaultDeleteIds(listOf(groupA, groupB)))
        assertEquals(emptySet(), DuplicatePicker.bulkDefaultDeleteIds(emptyList()))
        assertEquals(emptySet(), DuplicatePicker.bulkDefaultDeleteIds(listOf(listOf(copy(6)))))
    }

    @Test fun bulkToggleNeverSelectsEveryCopyOfAGroup() {
        val groupA = listOf(copy(1, "/m/a.mp3"), copy(2, "/sync/a.mp3"))
        val groupB = listOf(copy(3, "/m/b.mp3"), copy(4, "/sync/b.mp3"), copy(5, "/sync2/b.mp3"))
        val groups = listOf(groupA, groupB)

        // Checking and unchecking ordinary copies works.
        var selected = DuplicatePicker.toggleBulkSelection(groups, emptySet(), 1L)
        assertEquals(setOf(1L), selected)
        selected = DuplicatePicker.toggleBulkSelection(groups, selected, 1L)
        assertEquals(emptySet(), selected)

        // The last kept copy of a group cannot be checked, whichever copy that is.
        selected = setOf(1L, 3L, 4L)
        assertTrue(DuplicatePicker.isLastKeptCopy(groupA, selected, 2L))
        assertTrue(DuplicatePicker.isLastKeptCopy(groupB, selected, 5L))
        assertEquals(selected, DuplicatePicker.toggleBulkSelection(groups, selected, 2L))
        assertEquals(selected, DuplicatePicker.toggleBulkSelection(groups, selected, 5L))

        // Swapping the kept copy works: uncheck one, then the previously kept copy becomes selectable.
        selected = DuplicatePicker.toggleBulkSelection(groups, selected, 1L)
        assertFalse(DuplicatePicker.isLastKeptCopy(groupA, selected, 2L))
        assertEquals(setOf(3L, 4L, 2L), DuplicatePicker.toggleBulkSelection(groups, selected, 2L))

        // Unknown ids and already-selected ids are not last-kept.
        assertFalse(DuplicatePicker.isLastKeptCopy(groupA, selected, 99L))
        assertEquals(selected, DuplicatePicker.toggleBulkSelection(groups, selected, 99L))
        assertFalse(DuplicatePicker.isLastKeptCopy(groupA, setOf(1L), 1L))
    }

    @Test fun eachDeletedCopyIsPairedWithTheBestOneThatStays() {
        val low = copy(1, bitrate = 128)
        val mid = copy(2, bitrate = 256)
        val best = copy(3, bitrate = 320)
        val alone = copy(4)
        val alsoAlone = copy(5)
        val groups = listOf(listOf(low, mid, best), listOf(alone, alsoAlone))
        assertEquals(mapOf(1L to best, 2L to best), DuplicatePicker.keptCopies(groups, setOf(1L, 2L)).mapKeys { it.key.id })
        // The user kept the middle one, and in the second group nothing.
        assertEquals(mapOf(1L to mid, 3L to mid), DuplicatePicker.keptCopies(groups, setOf(1L, 3L, 4L, 5L)).mapKeys { it.key.id })
    }
}
