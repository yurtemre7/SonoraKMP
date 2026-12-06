package de.yurtemre.sonora.shared.library

import de.yurtemre.sonora.shared.model.AlbumGroup
import de.yurtemre.sonora.shared.model.AlbumSort
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ColourCrateTest {
    private val red = 0xFFE53935.toInt()
    private val orange = 0xFFFF9800.toInt()
    private val green = 0xFF43A047.toInt()
    private val blue = 0xFF1E88E5.toInt()
    private val pink = 0xFFFF1493.toInt()
    private val wrapRed = 0xFFE5395F.toInt() // hue ~348, still the red sector
    private val grey = 0xFF808080.toInt()
    private val black = 0xFF000000.toInt()

    private fun album(name: String, vararg seeds: Int?) =
        AlbumGroup(name, "A", seeds.mapIndexed { i, s -> song(id = name.hashCode() * 10L + i, album = name).copy(seedColor = s) })

    @Test fun bucketsFollowThirtyDegreeSectors() {
        assertEquals(0, ColourCrate.bucketOf(red))
        assertEquals(1, ColourCrate.bucketOf(orange))
        assertEquals(4, ColourCrate.bucketOf(green))
        assertEquals(7, ColourCrate.bucketOf(blue))
        assertEquals(11, ColourCrate.bucketOf(pink))
        assertEquals(0, ColourCrate.bucketOf(wrapRed))
        assertEquals(ColourCrate.NEUTRAL, ColourCrate.bucketOf(grey))
        assertEquals(ColourCrate.NEUTRAL, ColourCrate.bucketOf(black))
    }

    @Test fun albumSeedIsTheMostCommonSongSeed() {
        assertEquals(green, ColourCrate.albumSeed(album("x", red, green, green)))
        assertEquals(red, ColourCrate.albumSeed(album("x", red, green)))
        assertEquals(blue, ColourCrate.albumSeed(album("x", null, blue)))
        assertNull(ColourCrate.albumSeed(album("x", null, null)))
        assertEquals(ColourCrate.NONE, ColourCrate.bucketOf(album("x", null)))
    }

    @Test fun sortsByHueThenNeutralThenNoSeed() {
        val albums = listOf(album("none", null), album("grey", grey), album("blue", blue), album("pink", pink), album("red", red), album("green", green), album("black", black))
        assertEquals(
            listOf("red", "green", "blue", "pink", "black", "grey", "none"),
            ColourCrate.sort(albums).map { it.name },
        )
    }

    @Test fun descendingReversesColoursButKeepsNoSeedLast() {
        val albums = listOf(album("none", null), album("blue", blue), album("red", red), album("grey", grey))
        assertEquals(listOf("grey", "blue", "red", "none"), ColourCrate.sort(albums, ascending = false).map { it.name })
    }

    @Test fun wrapAroundRedSortsBeforeOrangeSideRed() {
        val albums = listOf(album("red", red), album("wrap", wrapRed))
        assertEquals(listOf("wrap", "red"), ColourCrate.sort(albums).map { it.name })
    }

    @Test fun nameBreaksTiesAndSorterDelegates() {
        val albums = listOf(album("b", red), album("a", red), album("z", null))
        assertEquals(listOf("a", "b", "z"), LibrarySorter.sortAlbums(albums, AlbumSort.Colour, true).map { it.name })
    }

    @Test fun chipsListNonEmptyBucketsInOrderWithCounts() {
        val albums = ColourCrate.sort(listOf(album("n", null), album("r1", red), album("r2", red), album("g", grey), album("b", blue)))
        val chips = ColourCrate.chips(albums)
        assertEquals(listOf(0, 7, ColourCrate.NEUTRAL, ColourCrate.NONE), chips.map { it.bucket })
        assertEquals(listOf(2, 1, 1, 1), chips.map { it.count })
        assertEquals(red, chips[0].swatch)
        assertNull(chips.last().swatch)
    }

    @Test fun filterKeepsOrderAndNullKeepsAll() {
        val albums = ColourCrate.sort(listOf(album("r2", red), album("b", blue), album("r1", red)))
        assertEquals(listOf("r1", "r2"), ColourCrate.filter(albums, 0).map { it.name })
        assertEquals(3, ColourCrate.filter(albums, null).size)
        assertEquals(emptyList(), ColourCrate.filter(albums, 3))
    }
}
