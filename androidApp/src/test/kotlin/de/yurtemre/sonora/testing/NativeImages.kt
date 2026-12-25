package de.yurtemre.sonora.testing

import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.os.Build
import org.robolectric.shadows.ShadowView
import java.io.File

/**
 * Decodes one small picture on the calling thread, once per Robolectric sandbox. Robolectric's native graphics abort
 * the whole test process ("Class not found: java/nio/FloatBuffer") when the first pictures are decoded on several
 * threads at once, which a screen full of covers does.
 */
object NativeImages {
    private val ready by lazy {
        // From a file, as covers are: a picture in memory takes another path, and the abort stays possible.
        val file = File.createTempFile("warmup", ".png")
        try {
            file.outputStream().use { Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, it) }
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(file))
        } finally {
            file.delete()
        }
    }

    fun warmUp() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && ShadowView.useRealGraphics()) ready
    }
}
