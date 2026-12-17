package de.yurtemre.sonora.ui.components.backdrop

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.LruCache
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import de.yurtemre.sonora.shared.model.CornerColors
import de.yurtemre.sonora.shared.model.CornerPalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream

/** Corner colours of [DEMO_COVER] (teal, violet, amber, rose); [DemoCover] paints the same four. */
internal val DemoPalette = CornerPalette(
    topStart = 0xFF2A9D8F.toInt(),
    topEnd = 0xFF7B5CD6.toInt(),
    bottomStart = 0xFFF2B24B.toInt(),
    bottomEnd = 0xFFE5677F.toInt(),
)

/** Result of loading [path]'s palette: [palette] is null when the cover could not be read. */
internal data class PaletteLoad(val path: String?, val palette: CornerPalette?)

/** Raw (un-accented) corner palettes by artwork path; covers are tiny so 64 entries cost next to nothing. */
private val paletteCache = LruCache<String, CornerPalette>(64)

/** Coarse cover grids by artwork path (see [CoverGrid]); ~4 KB each, kept in memory only. */
private val gridCache = LruCache<String, CoverGrid>(32)

/** Paths whose cover could not be decoded, with the time of the failure; retried after [FAILURE_TTL_MS]. */
private val failureCache = LruCache<String, Long>(64)

private const val FAILURE_TTL_MS = 60_000L

private const val DECODE_PX = 48

private const val DISK_DIR = "corner_palettes"

@Volatile
private var diskCache: PaletteDiskCache? = null

private fun diskCache(context: Context): PaletteDiskCache =
    diskCache ?: PaletteDiskCache(File(context.cacheDir, DISK_DIR)).also { diskCache = it }

private fun recentlyFailed(path: String): Boolean =
    failureCache.get(path)?.let { System.currentTimeMillis() - it < FAILURE_TTL_MS } == true

/**
 * The four corner colours of the cover at [artworkPath] (accented with [seed] for flat-bordered covers), or null
 * while it loads, when there is no artwork or when it cannot be decoded.
 */
@Composable
fun rememberCornerPalette(artworkPath: String?, seed: Int?): CornerPalette? =
    rememberPaletteLoad(artworkPath, seed)?.palette

/**
 * Like [rememberCornerPalette] but tells "still loading" (null) apart from "loaded, no palette" ([PaletteLoad] with a
 * null palette). The returned value always belongs to [artworkPath]; a cache hit is returned in the same frame.
 */
@Composable
internal fun rememberPaletteLoad(artworkPath: String?, seed: Int?): PaletteLoad? {
    val context = LocalContext.current.applicationContext
    val immediate = remember(artworkPath) { immediateLoad(artworkPath) }
    val produced by produceState<PaletteLoad?>(initialValue = immediate, artworkPath) {
        if (artworkPath == null) return@produceState
        value = immediateLoad(artworkPath)
            ?: PaletteLoad(artworkPath, withContext(Dispatchers.Default) { loadPalette(context, artworkPath) })
    }
    val raw = immediate ?: produced?.takeIf { it.path == artworkPath }
    return remember(raw, seed) {
        raw?.let { r ->
            val p = r.palette
            if (p == null || r.path == DEMO_COVER) r else r.copy(palette = runCatching { CornerColors.withAccent(p, seed) }.getOrDefault(p))
        }
    }
}

private fun immediateLoad(path: String?): PaletteLoad? = when (path) {
    null -> PaletteLoad(null, null)
    DEMO_COVER -> PaletteLoad(DEMO_COVER, DemoPalette)
    else -> paletteCache.get(path)?.let { PaletteLoad(path, it) }
        ?: if (recentlyFailed(path)) PaletteLoad(path, null) else null
}

/** Modification time of a plain file artwork path or file:// uri; null for content:// and missing files. */
private fun artworkMtime(path: String): Long? = try {
    val file = when {
        path.startsWith("content://") -> null
        path.startsWith("file://") -> Uri.parse(path).path?.let(::File)
        else -> File(path)
    }
    file?.takeIf { it.isFile }?.lastModified()
} catch (_: Throwable) {
    null
}

/** Memory, then disk, then a real decode; stores the outcome (failures only briefly) in every layer. */
private fun loadPalette(context: Context, path: String): CornerPalette? {
    paletteCache.get(path)?.let { return it }
    if (recentlyFailed(path)) return null
    val mtime = artworkMtime(path)
    val disk = if (mtime != null) diskCache(context) else null
    if (disk != null && mtime != null) {
        disk.read(path, mtime)?.let { paletteCache.put(path, it); return it }
    }
    val decoded = decodeCover(context, path)?.let { (palette, grid) ->
        if (grid != null) gridCache.put(path, grid)
        palette
    }
    if (decoded != null) {
        paletteCache.put(path, decoded)
        if (disk != null && mtime != null) disk.write(path, mtime, decoded)
    } else {
        failureCache.put(path, System.currentTimeMillis())
    }
    return decoded
}

/** A cover grid and whether it is still being loaded ([grid] is null both while loading and when the cover is unreadable). */
internal class CoverGridLoad(val grid: CoverGrid?, val loading: Boolean)

/**
 * The cover's [CoverGrid] (a coarse picture used to find what a cropped band of the cover looks like), loaded off the
 * main thread and cached per path; a cache hit is returned in the same frame.
 */
@Composable
internal fun rememberCoverGridLoad(artworkPath: String?): CoverGridLoad {
    val context = LocalContext.current.applicationContext
    val immediate = remember(artworkPath) { immediateGrid(artworkPath) }
    // The path in the pair says which cover a result belongs to; null until the first load has finished.
    val produced by produceState<Pair<String?, CoverGrid?>>(
        if (immediate != null) Pair(artworkPath, immediate) else Pair(null, null), artworkPath,
    ) {
        if (artworkPath == null || immediate != null) return@produceState
        value = Pair(artworkPath, withContext(Dispatchers.Default) { loadGrid(context, artworkPath) })
    }
    if (artworkPath == null) return CoverGridLoad(null, false)
    if (immediate != null) return CoverGridLoad(immediate, false)
    return if (produced.first == artworkPath) CoverGridLoad(produced.second, false) else CoverGridLoad(null, true)
}

private fun immediateGrid(path: String?): CoverGrid? = when (path) {
    null -> null
    DEMO_COVER -> CoverGrid(2, 2, intArrayOf(DemoPalette.topStart, DemoPalette.topEnd, DemoPalette.bottomStart, DemoPalette.bottomEnd), 1f)
    else -> gridCache.get(path)
}

/** Memory, then one decode that also fills the palette caches. */
private fun loadGrid(context: Context, path: String): CoverGrid? {
    immediateGrid(path)?.let { return it }
    if (recentlyFailed(path)) return null
    val decoded = decodeCover(context, path)
    if (decoded == null) {
        failureCache.put(path, System.currentTimeMillis())
        return null
    }
    val (palette, grid) = decoded
    if (palette != null && paletteCache.get(path) == null) {
        paletteCache.put(path, palette)
        artworkMtime(path)?.let { diskCache(context).write(path, it, palette) }
    }
    if (grid != null) gridCache.put(path, grid)
    return grid
}

/** Decodes [path] (file path, file:// or content:// uri) to ~[DECODE_PX] px once and builds both the corner palette and the grid; null on failure. */
private fun decodeCover(context: Context, path: String): Pair<CornerPalette?, CoverGrid?>? = try {
    fun open(): InputStream? = when {
        path.startsWith("content://") -> context.contentResolver.openInputStream(Uri.parse(path))
        path.startsWith("file://") -> Uri.parse(path).path?.let { p -> File(p).takeIf { it.isFile }?.inputStream() }
        else -> File(path).takeIf { it.isFile }?.inputStream()
    }
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    open()?.use { BitmapFactory.decodeStream(it, null, bounds) }
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) null else {
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= DECODE_PX && bounds.outHeight / (sample * 2) >= DECODE_PX) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample; inPreferredConfig = Bitmap.Config.ARGB_8888 }
        val bmp = open()?.use { BitmapFactory.decodeStream(it, null, opts) }
        if (bmp == null) null else try {
            val w = bmp.width
            val h = bmp.height
            val pixels = IntArray(w * h)
            bmp.getPixels(pixels, 0, w, 0, 0, w, h)
            Pair(CornerColors.extract(pixels, w, h), CoverGrid.from(pixels, w, h))
        } finally {
            bmp.recycle()
        }
    }
} catch (_: Throwable) {
    null
}
