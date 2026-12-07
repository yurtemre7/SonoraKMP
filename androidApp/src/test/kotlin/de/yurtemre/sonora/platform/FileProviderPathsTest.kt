package de.yurtemre.sonora.platform

import android.app.Application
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

    private fun file(dir: File, name: String) = File(dir, name).apply { parentFile?.mkdirs(); writeText("x") }

    @Test fun pathsXmlOnlyExposesShareAndUpdates() {
        val xml = app.resources.getXml(de.yurtemre.sonora.R.xml.file_paths)
        val entries = mutableListOf<Pair<String, String?>>()
        while (xml.eventType != org.xmlpull.v1.XmlPullParser.END_DOCUMENT) {
            if (xml.eventType == org.xmlpull.v1.XmlPullParser.START_TAG && xml.name != "paths") {
                entries += xml.name to xml.getAttributeValue(null, "path")
            }
            xml.next()
        }
        assertEquals(listOf("cache-path" to "share/", "cache-path" to "updates/"), entries)
    }

    /** Lyric cards (row 24) live in a subfolder of the existing `share/` entry, so file_paths.xml needs no new entry. */
    @Test fun lyricCardsDirIsInsideTheExposedShareDir() {
        val card = File(File(app.cacheDir, de.yurtemre.sonora.shared.lyrics.LyricCard.CACHE_SUBDIR), "lyric-card-x-1.png")
        assertTrue(card.canonicalPath.startsWith(File(app.cacheDir, "share").canonicalPath + File.separator))
        card.parentFile!!.mkdirs(); card.writeText("x")
        val uri = androidx.core.content.FileProvider.getUriForFile(app, "${app.packageName}.fileprovider", card)
        assertEquals("content", uri.scheme)
    }

    @Test fun stageForShareCopiesIntoShareDir() {
        val src = file(java.nio.file.Files.createTempDirectory("music").toFile(), "song.mp3")
        val staged = ShareHelper.stageForShare(app, src)
        assertEquals(File(app.cacheDir, "share").canonicalPath, staged.parentFile!!.canonicalPath)
        val already = file(File(app.cacheDir, "share"), "b.m3u")
        assertEquals(already, ShareHelper.stageForShare(app, already))
    }
}
