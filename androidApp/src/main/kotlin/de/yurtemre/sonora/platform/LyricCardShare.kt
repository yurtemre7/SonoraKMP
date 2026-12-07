package de.yurtemre.sonora.platform

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import androidx.core.content.FileProvider
import androidx.core.content.res.ResourcesCompat
import de.yurtemre.sonora.R
import de.yurtemre.sonora.shared.lyrics.LyricCard
import de.yurtemre.sonora.shared.lyrics.LyricCardContent
import java.io.File

/** Colours and strings of one card, resolved by the caller from the current theme and app language. */
data class LyricCardStyle(
    val background: Int,
    val foreground: Int,
    val accent: Int,
    val brand: String,
    val creditLrclib: String,
)

/**
 * Renders ONE lyric line as a local bitmap (title, artist, the line, Sleeve typography, no cover art) and hands it to
 * the system share sheet through the FileProvider. No network; the only thing kept is the PNG in
 * `cacheDir/share/lyric-cards/`, and the previous card there is deleted before the next one is written.
 */
object LyricCardShare {
    private const val SIZE = 1080
    private const val PAD = 96f

    fun share(context: Context, content: LyricCardContent, timeMs: Long, style: LyricCardStyle): Boolean = try {
        val dir = File(context.cacheDir, LyricCard.CACHE_SUBDIR).apply { mkdirs() }
        LyricCard.staleFiles(dir.list().orEmpty().toList()).forEach { File(dir, it).delete() }
        val file = File(dir, LyricCard.fileName(content.title, timeMs))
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

    internal fun render(context: Context, content: LyricCardContent, style: LyricCardStyle): Bitmap {
        val base = ResourcesCompat.getFont(context, R.font.bricolage_grotesque) ?: Typeface.DEFAULT
        val bold = Typeface.create(base, Typeface.BOLD)
        val bitmap = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(style.background)
        val width = (SIZE - 2 * PAD).toInt()

        fun paint(size: Float, color: Int, face: Typeface) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = size; this.color = color; typeface = face
        }
        fun layout(text: String, p: TextPaint, maxLines: Int) =
            StaticLayout.Builder.obtain(text, 0, text.length, p, width)
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setMaxLines(maxLines)
                .setEllipsize(TextUtils.TruncateAt.END)
                .build()

        // Brand, top.
        val brand = layout(style.brand.uppercase(), paint(34f, style.accent, bold).apply { letterSpacing = 0.12f }, 1)
        canvas.save(); canvas.translate(PAD, PAD); brand.draw(canvas); canvas.restore()

        // Footer: title, artist, optional credit, stacked from the bottom.
        val footer = ArrayList<StaticLayout>()
        footer += layout(content.title, paint(48f, style.foreground, bold), 1)
        if (content.artist.isNotBlank()) footer += layout(content.artist, paint(38f, style.foreground, base), 1)
        if (content.creditLrclib) footer += layout(style.creditLrclib, paint(30f, style.accent, base), 1)
        val gap = 10f
        val footerHeight = footer.sumOf { it.height.toDouble() }.toFloat() + gap * (footer.size - 1)
        var y = SIZE - PAD - footerHeight
        footer.forEach { l -> canvas.save(); canvas.translate(PAD, y); l.draw(canvas); canvas.restore(); y += l.height + gap }

        // The line: as large as fits between the brand and the footer.
        val top = PAD + brand.height + 48f
        val bottom = SIZE - PAD - footerHeight - 64f
        var size = 96f
        var line = layout(content.line, paint(size, style.foreground, bold), 8)
        while (size > 40f && (line.height > bottom - top || line.lineCount > 6)) {
            size -= 4f
            line = layout(content.line, paint(size, style.foreground, bold), 8)
        }
        canvas.save()
        canvas.translate(PAD, top + ((bottom - top) - line.height).coerceAtLeast(0f) / 2f)
        line.draw(canvas)
        canvas.restore()
        return bitmap
    }
}
