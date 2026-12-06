package de.yurtemre.sonora.shared.library

import de.yurtemre.sonora.shared.model.AlbumGroup
import kotlin.math.max
import kotlin.math.min

/**
 * Colour crate (roadmap 44, D-94): albums ordered and filtered by the seed colour stored per song.
 * Pure; it only reads the stored `Song.seedColor`, never a bitmap.
 *
 * A bucket is 0..11 for a 30 degree hue sector (0 = red, 1 = orange ... 11 = pink), [NEUTRAL] for
 * greys, black and white, and [NONE] for albums without any stored seed (always last).
 */
object ColourCrate {
    const val SECTORS = 12
    const val NEUTRAL = 12
    const val NONE = 13

    /** One entry of the colour chip rail: [bucket], album [count] and a representative [swatch] (ARGB, null for [NONE]). */
    data class Chip(val bucket: Int, val count: Int, val swatch: Int?)

    /** The seed shared by most songs of [album] (ties: the first one); null when no song has one. */
    fun albumSeed(album: AlbumGroup): Int? {
        val counts = LinkedHashMap<Int, Int>()
        for (s in album.songs) s.seedColor?.let { counts[it] = (counts[it] ?: 0) + 1 }
        var best: Int? = null
        var bestCount = 0
        for ((c, n) in counts) if (n > bestCount) { best = c; bestCount = n }
        return best
    }

    /** Bucket of an ARGB seed: a hue sector 0..11 or [NEUTRAL]. */
    fun bucketOf(argb: Int): Int {
        val b = SeedColorBuckets.bucketOf(argb)
        if (b == SeedColorBuckets.NEUTRAL) return NEUTRAL
        val degrees = b.removePrefix("hue_").toIntOrNull() ?: return NEUTRAL
        return (degrees / 30) % SECTORS
    }

    fun bucketOf(album: AlbumGroup): Int = albumSeed(album)?.let { bucketOf(it) } ?: NONE

    /** Hue in degrees 0..360 (0 for greys). */
    fun hueOf(argb: Int): Double {
        val r = ((argb shr 16) and 0xFF) / 255.0
        val g = ((argb shr 8) and 0xFF) / 255.0
        val b = (argb and 0xFF) / 255.0
        val mx = max(r, max(g, b))
        val delta = mx - min(r, min(g, b))
        if (delta == 0.0) return 0.0
        val h = when {
            mx == r -> 60 * (((g - b) / delta) % 6)
            mx == g -> 60 * ((b - r) / delta + 2)
            else -> 60 * ((r - g) / delta + 4)
        }
        return if (h < 0) h + 360 else h
    }

    /** HSL lightness 0..1. */
    fun lightnessOf(argb: Int): Double {
        val r = ((argb shr 16) and 0xFF) / 255.0
        val g = ((argb shr 8) and 0xFF) / 255.0
        val b = (argb and 0xFF) / 255.0
        return (max(r, max(g, b)) + min(r, min(g, b))) / 2
    }

    private class Keyed(val album: AlbumGroup, val bucket: Int, val hue: Double, val light: Double)

    /**
     * Colour order: hue sectors red to pink (by hue, then lightness), then neutrals (dark to light),
     * then albums without a seed. [ascending] = false reverses the coloured part; albums without a
     * seed stay last either way. Ties break on album name, so the order is stable.
     */
    fun sort(albums: List<AlbumGroup>, ascending: Boolean = true): List<AlbumGroup> {
        val keyed = albums.map { a ->
            val seed = albumSeed(a)
            if (seed == null) Keyed(a, NONE, 0.0, 0.0)
            else {
                val bucket = bucketOf(seed)
                // Red wraps around 0: hues of 345..360 sort before 0..15.
                val hue = if (bucket == NEUTRAL) 0.0 else hueOf(seed).let { if (bucket == 0 && it > 180) it - 360 else it }
                Keyed(a, bucket, hue, lightnessOf(seed))
            }
        }
        val coloured = keyed.filter { it.bucket != NONE }
        val none = keyed.filter { it.bucket == NONE }
        val c = compareBy<Keyed>({ it.bucket }, { it.hue }, { it.light }, { it.album.name.lowercase() })
        val ordered = coloured.sortedWith(if (ascending) c else c.reversed())
        val tail = none.sortedBy { it.album.name.lowercase() }
        return (ordered + tail).map { it.album }
    }

    /** Chips for the buckets that hold at least one album, in colour order; the swatch is the first seed met in [albums]. */
    fun chips(albums: List<AlbumGroup>): List<Chip> {
        val counts = IntArray(NONE + 1)
        val swatches = arrayOfNulls<Int>(NONE + 1)
        for (a in albums) {
            val seed = albumSeed(a)
            val b = if (seed == null) NONE else bucketOf(seed)
            counts[b]++
            if (seed != null && swatches[b] == null) swatches[b] = seed
        }
        return (0..NONE).filter { counts[it] > 0 }.map { Chip(it, counts[it], swatches[it]) }
    }

    /** Albums in [bucket], keeping their order; null keeps all. */
    fun filter(albums: List<AlbumGroup>, bucket: Int?): List<AlbumGroup> =
        if (bucket == null) albums else albums.filter { bucketOf(it) == bucket }
}
