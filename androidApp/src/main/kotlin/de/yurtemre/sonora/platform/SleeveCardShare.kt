package de.yurtemre.sonora.platform

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import androidx.core.content.FileProvider
import androidx.core.content.res.ResourcesCompat
import de.yurtemre.sonora.R
import java.io.File

data class SleeveCardContent(
    val title: String,
    val artist: String,
    val album: String,
    val metaLine: String,
    val artworkPath: String?,
)

data class SleeveCardStyle(
    val background: Int,
    val surface: Int,
    val foreground: Int,
    val accent: Int,
    val brand: String,
)

/**
 * Renders a 4:5 Sleeve artwork card (cover art, Bricolage Grotesque typography, album & format line)
 * locally to `cacheDir/share/sleeve-cards/` and hands it to the system share sheet via FileProvider.
 */
object SleeveCardShare {
    private const val WIDTH = 1080
    private const val HEIGHT = 1350
    private const val PAD = 84f
    private const val CACHE_SUBDIR = "share/sleeve-cards"

    fun share(context: Context, content: SleeveCardContent, style: SleeveCardStyle): Boolean = try {
        val dir = File(context.cacheDir, CACHE_SUBDIR).apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val safeName = content.title.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-').ifEmpty { "track" }
        val file = File(dir, "sleeve-$safeName.png")
        val bitmap = render(context, content, style)
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = ClipData.newRawUri(null, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(send, context.getString(R.string.platform_share_chooser_title))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(chooser)
        true
    } catch (_: Throwable) {
        false
    }

    internal fun render(context: Context, content: SleeveCardContent, style: SleeveCardStyle): Bitmap {
        val base = ResourcesCompat.getFont(context, R.font.bricolage_grotesque) ?: Typeface.DEFAULT
        val bold = Typeface.create(base, Typeface.BOLD)
        val bitmap = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(style.background)

        val contentW = (WIDTH - 2 * PAD).toInt()
        val artSize = contentW.toFloat()
        val artRect = RectF(PAD, PAD, PAD + artSize, PAD + artSize)
        val artPath = Path().apply { addRoundRect(artRect, 28f, 28f, Path.Direction.CW) }

        canvas.save()
        canvas.clipPath(artPath)
        val decoded = content.artworkPath?.let { path ->
            runCatching { decodeSampled(path, contentW) }.getOrNull()
        }
        if (decoded != null) {
            val src = centerSquareRect(decoded.width, decoded.height)
            canvas.drawBitmap(decoded, src, artRect, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
            decoded.recycle()
        } else {
            canvas.drawRect(artRect, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = style.surface })
            val notePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                textSize = 220f
                color = style.accent
                typeface = bold
                textAlign = Paint.Align.CENTER
            }
            val cy = artRect.centerY() - (notePaint.descent() + notePaint.ascent()) / 2f
            canvas.drawText("♪", artRect.centerX(), cy, notePaint)
        }
        canvas.restore()

        fun paint(size: Float, color: Int, face: Typeface) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = size; this.color = color; typeface = face
        }
        fun layout(text: String, p: TextPaint, maxLines: Int) =
            StaticLayout.Builder.obtain(text, 0, text.length, p, contentW)
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setMaxLines(maxLines)
                .setEllipsize(TextUtils.TruncateAt.END)
                .build()

        var y = artRect.bottom + 44f
        val titleLayout = layout(content.title, paint(54f, style.foreground, bold), 2)
        canvas.save(); canvas.translate(PAD, y); titleLayout.draw(canvas); canvas.restore()
        y += titleLayout.height + 12f

        val subLine = listOf(content.artist, content.album).filter { it.isNotBlank() }.joinToString(" · ")
        if (subLine.isNotEmpty()) {
            val subLayout = layout(subLine, paint(36f, style.foreground, base), 1)
            canvas.save(); canvas.translate(PAD, y); subLayout.draw(canvas); canvas.restore()
            y += subLayout.height + 10f
        }

        val footerY = HEIGHT - PAD - 36f
        if (content.metaLine.isNotBlank()) {
            val metaLayout = layout(content.metaLine, paint(28f, style.accent, base), 1)
            canvas.save(); canvas.translate(PAD, footerY); metaLayout.draw(canvas); canvas.restore()
        }
        val brandPaint = paint(26f, style.accent, bold).apply {
            letterSpacing = 0.12f
            textAlign = Paint.Align.RIGHT
        }
        canvas.drawText(style.brand.uppercase(), WIDTH - PAD, footerY + 26f, brandPaint)

        return bitmap
    }

    private fun decodeSampled(path: String, reqSize: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= reqSize && bounds.outHeight / (sample * 2) >= reqSize) {
            sample *= 2
        }
        return BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample })
    }

    private fun centerSquareRect(w: Int, h: Int): Rect {
        val side = minOf(w, h)
        val left = (w - side) / 2
        val top = (h - side) / 2
        return Rect(left, top, left + side, top + side)
    }
}
