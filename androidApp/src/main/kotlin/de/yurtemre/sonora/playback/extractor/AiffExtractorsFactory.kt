package de.yurtemre.sonora.playback.extractor

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorsFactory

/** Wraps [delegate] and prepends [AiffExtractor]; its sniff is exact ('FORM'+'AIFF'/'AIFC') so other formats are unaffected. */
@OptIn(UnstableApi::class)
class AiffExtractorsFactory(private val delegate: ExtractorsFactory) : ExtractorsFactory {
    override fun createExtractors(): Array<Extractor> = arrayOf<Extractor>(AiffExtractor()) + delegate.createExtractors()

    override fun createExtractors(uri: Uri, responseHeaders: Map<String, List<String>>): Array<Extractor> =
        arrayOf<Extractor>(AiffExtractor()) + delegate.createExtractors(uri, responseHeaders)
}
