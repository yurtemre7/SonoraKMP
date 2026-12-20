package de.yurtemre.sonora.platform

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import de.yurtemre.sonora.shared.library.TagWriteRoute
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * D-118: a song MediaStore does not list (found by the library folder walk) is no longer "can't be edited": a file
 * the app can write is edited through a `file://` URI, which needs no MediaStore write prompt.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class TagFileAccessTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()

    @Test fun unindexedWritableFileIsWrittenDirectly() = runBlocking {
        val f = File(app.filesDir, "music/#miles.mp3").apply { parentFile?.mkdirs(); writeBytes(ByteArray(16)) }
        val target = TagFileAccess.resolve(app, f.path)
        assertEquals(TagWriteRoute.DirectFile, target.route)
        assertEquals("file", target.uri?.scheme)
        assertEquals(f.path, target.uri?.path)
        // A file:// target never goes into a MediaStore write request.
        assertTrue(TagFileAccess.writeRequests(app, listOf(target.uri!!)).isEmpty())
        assertNull(TagFileAccess.writeRequest(app, target.uri!!))
    }

    @Test fun missingFileHasNoUri() = runBlocking {
        val target = TagFileAccess.resolve(app, File(app.filesDir, "gone.mp3").path)
        assertNull(target.uri)
    }
}
