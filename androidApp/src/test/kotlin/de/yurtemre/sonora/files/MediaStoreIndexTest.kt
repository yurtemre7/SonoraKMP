package de.yurtemre.sonora.files

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import de.yurtemre.sonora.shared.scan.MediaStoreIndex
import de.yurtemre.sonora.testing.FakeMediaStore
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** LIB-30: how the app notices that music changed without scanning it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class MediaStoreIndexTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val store = FakeMediaStore(app).install()
    private val index = MediaStoreIndex(app.contentResolver)
    private fun token() = runBlocking { index.token(null) }

    @Test fun everyKindOfChangeGivesAnotherToken() {
        store.rows += FakeMediaStore.Row(1, "/m/1.mp3")
        store.rows += FakeMediaStore.Row(2, "/m/2.mp3")
        val seen = mutableListOf(assertNotNull(token()).let { token() })
        assertEquals("nothing changed", seen.last(), token())
        for (change in listOf<() -> Unit>(
            { store.rows += FakeMediaStore.Row(3, "/m/3.mp3") },
            { store.rows[0].modified++ },
            { store.rows[0].size++ },
            { store.rows.removeAt(1) },
        )) {
            change()
            assertNotEquals(seen.last(), token())
            seen += token()
        }
        assertEquals(seen.size, seen.toSet().size)
    }

    @Test fun anEmptyIndexSaysNothing() = assertNull(token())

    @Test fun aFileIsGoneOnlyWhenItsStorageIsThere() {
        val file = File(app.cacheDir, "a.mp3").apply { writeText("a") }
        assertFalse(index.isGone(file.path))
        file.delete()
        assertTrue(index.isGone(file.path))
        assertFalse("an SD card that was taken out", index.isGone("/storage/1234-5678/Music/a.mp3"))
    }
}
