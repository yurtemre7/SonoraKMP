package de.yurtemre.sonora.ui

import de.yurtemre.sonora.shared.model.CornerPalette
import de.yurtemre.sonora.ui.components.backdrop.PaletteDiskCache
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PaletteDiskCacheTest {
    private val palette = CornerPalette(0xFF2A9D8F.toInt(), -1, 0, 0x00123456)

    @Test
    fun serializationRoundTrips() {
        assertEquals(palette, PaletteDiskCache.parse(PaletteDiskCache.serialize(palette)))
    }

    @Test
    fun parseRejectsMalformedInput() {
        assertNull(PaletteDiskCache.parse(""))
        assertNull(PaletteDiskCache.parse("v1,1,2,3"))
        assertNull(PaletteDiskCache.parse("v1,1,2,3,x"))
        assertNull(PaletteDiskCache.parse("v0,1,2,3,4"))
    }

    @Test
    fun keyDependsOnPathAndMtime() {
        val a = PaletteDiskCache.fileName("/art/a.jpg", 1L)
        assertEquals(a, PaletteDiskCache.fileName("/art/a.jpg", 1L))
        assertNotEquals(a, PaletteDiskCache.fileName("/art/a.jpg", 2L))
        assertNotEquals(a, PaletteDiskCache.fileName("/art/b.jpg", 1L))
        assertEquals(40, a.length)
    }
}
