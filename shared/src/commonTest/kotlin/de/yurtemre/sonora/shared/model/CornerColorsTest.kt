package de.yurtemre.sonora.shared.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CornerColorsTest {
    private val red = 0xFFFF0000.toInt()
    private val green = 0xFF00FF00.toInt()
    private val blue = 0xFF0000FF.toInt()
    private val white = 0xFFFFFFFF.toInt()
    private val black = 0xFF000000.toInt()

    private fun ch(c: Int, shift: Int) = (c ushr shift) and 0xFF

    @Test fun uniformImageGivesUniformPalette() {
        val c = 0xFF336699.toInt()
        val p = CornerColors.extract(IntArray(100) { c }, 10, 10)!!
        assertEquals(CornerPalette(c, c, c, c), p)
    }

    @Test fun fourColourImageGivesEachCorner() {
        val w = 20; val h = 20
        val px = IntArray(w * h) { i ->
            val x = i % w; val y = i / w
            when {
                y < 10 && x < 10 -> red
                y < 10 -> green
                x < 10 -> blue
                else -> white
            }
        }
        assertEquals(CornerPalette(red, green, blue, white), CornerColors.extract(px, w, h))
    }

    @Test fun patchAveragesOnlyTheCornerSquare() {
        // 10x10, patch 0.2 -> 2x2 square. Top-start: 2 black + 2 white pixels average to mid grey.
        val px = IntArray(100) { 0xFF404040.toInt() }
        px[0] = black; px[1] = black; px[10] = white; px[11] = white
        val p = CornerColors.extract(px, 10, 10, patch = 0.2f)!!
        assertEquals(127, ch(p.topStart, 16))
        assertEquals(0xFF404040.toInt(), p.bottomEnd)
    }

    @Test fun tinyImageUsesAtLeastOnePixel() {
        val px = intArrayOf(red, green, blue, white)
        assertEquals(CornerPalette(red, green, blue, white), CornerColors.extract(px, 2, 2, patch = 0.01f))
    }

    @Test fun transparentPixelsAreIgnored() {
        val c = 0xFF204060.toInt()
        // 4x4, patch 0.5 -> 2x2 per corner; in the top-start corner three pixels are transparent.
        val px = IntArray(16) { c }
        px[0] = 0x00FF0000; px[1] = 0x00FF0000; px[4] = 0x00FF0000
        val p = CornerColors.extract(px, 4, 4, patch = 0.5f)!!
        assertEquals(c, p.topStart)
    }

    @Test fun cornerWithNoOpaquePixelFallsBackToAverageOfOthers() {
        val px = IntArray(16) { 0xFF000000.toInt() }
        // Top-end corner (x 2..3, y 0..1) is fully transparent; others are red / green / blue-ish.
        for (y in 0..1) for (x in 2..3) px[y * 4 + x] = 0
        for (y in 0..1) for (x in 0..1) px[y * 4 + x] = 0xFF600000.toInt()
        for (y in 2..3) for (x in 0..1) px[y * 4 + x] = 0xFF006000.toInt()
        for (y in 2..3) for (x in 2..3) px[y * 4 + x] = 0xFF000060.toInt()
        val p = CornerColors.extract(px, 4, 4, patch = 0.5f)!!
        val expected = 0xFF202020.toInt() // average of 0x60,0,0 / 0,0x60,0 / 0,0,0x60 per channel = 0x20
        assertEquals(expected, p.topEnd)
        assertEquals(0xFF600000.toInt(), p.topStart)
    }

    @Test fun fullyTransparentOrEmptyOrInvalidIsNull() {
        assertNull(CornerColors.extract(IntArray(16) { 0x05FFFFFF }, 4, 4))
        assertNull(CornerColors.extract(IntArray(0), 0, 0))
        assertNull(CornerColors.extract(IntArray(0), 4, 4))
        assertNull(CornerColors.extract(IntArray(4), 0, 4))
        assertNull(CornerColors.extract(IntArray(3), 2, 2))
    }

    @Test fun bilinearHitsCornersAndCentre() {
        val p = CornerPalette(black, red, blue, white)
        assertEquals(p.topStart, CornerColors.bilinear(p, 0f, 0f))
        assertEquals(p.topEnd, CornerColors.bilinear(p, 1f, 0f))
        assertEquals(p.bottomStart, CornerColors.bilinear(p, 0f, 1f))
        assertEquals(p.bottomEnd, CornerColors.bilinear(p, 1f, 1f))
        val c = CornerColors.bilinear(p, 0.5f, 0.5f)
        // red channel: (0 + 255 + 0 + 255) / 4 = 127.5, blue: (0 + 0 + 255 + 255) / 4, green: 255 / 4.
        assertEquals(128, ch(c, 16))
        assertEquals(64, ch(c, 8))
        assertEquals(128, ch(c, 0))
        assertEquals(255, ch(c, 24))
    }

    @Test fun bilinearEdgeMidpointAndClamping() {
        val p = CornerPalette(black, white, black, white)
        assertEquals(128, ch(CornerColors.bilinear(p, 0.5f, 0.3f), 0))
        assertEquals(CornerColors.bilinear(p, 0f, 0f), CornerColors.bilinear(p, -3f, -1f))
        assertEquals(CornerColors.bilinear(p, 1f, 1f), CornerColors.bilinear(p, 9f, 2f))
    }

    @Test fun bilinearInterpolatesAlpha() {
        val p = CornerPalette(0x00000000, 0xFF000000.toInt(), 0x00000000, 0xFF000000.toInt())
        assertEquals(128, ch(CornerColors.bilinear(p, 0.5f, 0f), 24))
    }

    @Test fun withAccentMixesSeedIntoBottomOfFlatPalette() {
        val flat = CornerPalette(0xFF808080.toInt(), 0xFF828282.toInt(), 0xFF808080.toInt(), 0xFF7E7E7E.toInt())
        val out = CornerColors.withAccent(flat, red)
        assertEquals(flat.topStart, out.topStart)
        assertEquals(flat.topEnd, out.topEnd)
        assertNotEquals(flat.bottomStart, out.bottomStart)
        // 0x80 + (0xFF - 0x80) * 0.35 = 172.85 -> 173; green 128 * 0.65 = 83.
        assertEquals(173, ch(out.bottomStart, 16))
        assertEquals(83, ch(out.bottomStart, 8))
        assertEquals(0xFF, ch(out.bottomStart, 24))
    }

    @Test fun withAccentLeavesVariedPaletteAndNullSeedAlone() {
        val varied = CornerPalette(red, green, blue, white)
        assertEquals(varied, CornerColors.withAccent(varied, 0xFFFFAA00.toInt()))
        val flat = CornerPalette(white, white, white, white)
        assertEquals(flat, CornerColors.withAccent(flat, null))
    }

    @Test fun scrimAlphaStaysInRange() {
        val palettes = listOf(
            CornerPalette(black, black, black, black),
            CornerPalette(white, white, white, white),
            CornerPalette(red, green, blue, white),
        )
        for (p in palettes) for (surface in listOf(black, white)) for (on in listOf(black, white)) {
            val a = CornerColors.scrimAlpha(p, surface, on)
            assertTrue(a in 0.35f..0.92f, "alpha $a out of range")
        }
    }

    @Test fun scrimAlphaIsMinimumWhenAlreadyReadable() {
        val dark = CornerPalette(black, black, black, black)
        assertEquals(0.35f, CornerColors.scrimAlpha(dark, black, white))
    }

    @Test fun scrimAlphaIsMaximumWhenUnreachable() {
        // White text over a white surface can never reach contrast, whatever the alpha.
        val p = CornerPalette(white, white, white, white)
        assertEquals(0.92f, CornerColors.scrimAlpha(p, white, white))
    }

    @Test fun scrimAlphaGrowsWithRequiredContrast() {
        // Light backdrop, dark surface scrim, white text: needs more scrim for higher contrast.
        val p = CornerPalette(0xFFCCCCCC.toInt(), 0xFFDDDDDD.toInt(), 0xFFBBBBBB.toInt(), 0xFFEEEEEE.toInt())
        val surface = 0xFF101010.toInt()
        var last = 0f
        for (min in listOf(1.5, 3.0, 4.5, 7.0)) {
            val a = CornerColors.scrimAlpha(p, surface, white, min)
            assertTrue(a >= last, "alpha $a should be >= $last at contrast $min")
            last = a
        }
        assertTrue(last > 0.35f)
    }

    @Test fun scrimAlphaResultMeetsContrastUnlessCapped() {
        val p = CornerPalette(white, 0xFFEEEEEE.toInt(), 0xFFDDDDDD.toInt(), 0xFFCCCCCC.toInt())
        val surface = 0xFF000000.toInt()
        val a = CornerColors.scrimAlpha(p, surface, white, 4.5)
        // Worst corner is white: composite grey g = 255 * (1 - a); contrast (1.05)/(L(g)+0.05) >= 4.5.
        val g = 255 * (1 - a)
        val s = g / 255.0
        val lin = Math.pow((s + 0.055) / 1.055, 2.4)
        assertTrue(1.05 / (lin + 0.05) >= 4.5 - 0.05, "contrast too low at alpha $a")
        // And the previous step must not have been enough (smallest alpha).
        if (a > 0.35f) {
            val g2 = 255 * (1 - (a - 0.01f))
            val s2 = g2 / 255.0
            val lin2 = Math.pow((s2 + 0.055) / 1.055, 2.4)
            assertTrue(1.05 / (lin2 + 0.05) < 4.5 + 0.1)
        }
    }
}
