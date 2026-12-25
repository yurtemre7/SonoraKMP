package de.yurtemre.sonora.testing

import android.content.Context
import coil3.ColorImage
import coil3.EventListener
import coil3.ImageLoader
import coil3.decode.DataSource
import coil3.fetch.Fetcher
import coil3.fetch.ImageFetchResult
import coil3.key.Keyer
import coil3.memory.MemoryCache
import coil3.request.ErrorResult
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import java.io.FileNotFoundException
import java.util.Collections

/** An image model for tests: loads as a plain colour, or fails when it is [gone]. Nothing is decoded. */
data class FakeCover(val name: String, val gone: Boolean = false)

/** A real Coil loader with a memory cache that serves [FakeCover]s and notes where each came from in [results]. */
class FakeCovers(context: Context) {
    val results: MutableList<String> = Collections.synchronizedList(ArrayList())

    val loader: ImageLoader = ImageLoader.Builder(context)
        .memoryCache { MemoryCache.Builder().maxSizeBytes(4L * 1024 * 1024).build() }
        .components {
            add(Keyer<FakeCover> { cover, _ -> cover.name })
            add(
                Fetcher.Factory<FakeCover> { cover, _, _ ->
                    Fetcher {
                        if (cover.gone) throw FileNotFoundException(cover.name)
                        ImageFetchResult(ColorImage(width = 64, height = 64), isSampled = false, dataSource = DataSource.DISK)
                    }
                },
            )
        }
        .eventListener(object : EventListener() {
            override fun onSuccess(request: ImageRequest, result: SuccessResult) { results += result.dataSource.name }
            override fun onError(request: ImageRequest, result: ErrorResult) { results += "error" }
        })
        .build()
}
