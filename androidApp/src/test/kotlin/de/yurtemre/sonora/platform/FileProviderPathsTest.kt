package de.yurtemre.sonora.platform

import android.app.Application
import androidx.core.content.FileProvider
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** D15: FileProvider exposes only `cacheDir/share` and `cacheDir/updates`; arbitrary paths must not resolve. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class FileProviderPathsTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val authority = "${app.packageName}.fileprovider"

    private fun file(dir: File, name: String) = File(dir, name).apply { parentFile?.mkdirs(); writeText("x") }

    @Test fun shareAndUpdatesResolve() {
        FileProvider.getUriForFile(app, authority, file(File(app.cacheDir, "share"), "a.m3u"))
        FileProvider.getUriForFile(app, authority, file(File(app.cacheDir, "updates"), "app.apk"))
    }

    @Test fun otherLocationsThrow() {
        val outside = listOf(
            file(app.cacheDir, "album_art/a.jpg"),
            file(app.filesDir, "remembered_sync.txt"),
            file(java.nio.file.Files.createTempDirectory("music").toFile(), "song.mp3"),
        )
        for (f in outside) {
            val threw = runCatching { FileProvider.getUriForFile(app, authority, f) }.exceptionOrNull()
            assertTrue("${f.path} should not resolve", threw is IllegalArgumentException)
        }
    }

    @Test fun stageForShareCopiesIntoShareDir() {
        val src = file(java.nio.file.Files.createTempDirectory("music").toFile(), "song.mp3")
        val staged = ShareHelper.stageForShare(app, src)
        assertEquals(File(app.cacheDir, "share").canonicalPath, staged.parentFile!!.canonicalPath)
        FileProvider.getUriForFile(app, authority, staged)
        val already = file(File(app.cacheDir, "share"), "b.m3u")
        assertEquals(already, ShareHelper.stageForShare(app, already))
    }
}
