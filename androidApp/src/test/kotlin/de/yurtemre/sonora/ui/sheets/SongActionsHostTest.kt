package de.yurtemre.sonora.ui.sheets

import android.app.AppOpsManager
import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.remember
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import de.yurtemre.sonora.R
import de.yurtemre.sonora.playback.api.PlaybackConnection
import de.yurtemre.sonora.playback.api.QueueItemUi
import de.yurtemre.sonora.playback.api.QueueUiState
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.settings.SettingsRepository
import de.yurtemre.sonora.testing.FakePlayback
import de.yurtemre.sonora.testing.startTestKoin
import de.yurtemre.sonora.testing.testSong
import de.yurtemre.sonora.ui.theme.SonoraTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.stopKoin
import org.koin.java.KoinJavaComponent.get
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowEnvironment
import java.io.File

/** The one song menu (UI-14): its messages outlive the sheet, and Delete works like in Folders (UI-43). */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class SongActionsHostTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val file = File(app.filesDir, "music/a.mp3").apply { parentFile!!.mkdirs(); writeText("audio") }
    private val song = testSong(1, "Tune").copy(filePath = file.path)

    /** A queue that really changes, so the entries of a deleted song can be followed. */
    private class QueuePlayback(private val base: FakePlayback, private val onRemove: () -> Unit = {}) : PlaybackConnection by base {
        override fun removeFromQueue(entryUid: Long) {
            onRemove()
            base.queue.update { q -> q.copy(items = q.items.filterNot { it.entryUid == entryUid }) }
        }
        override fun insertQueueItem(songId: Long, logicalIndex: Int) { inserted += songId to logicalIndex }
        val inserted = mutableListOf<Pair<Long, Int>>()
        val uids get() = base.queue.value.items.map { it.entryUid }
    }

    @After fun tearDown() = stopKoin()

    /** What "All files access" sets on the system page (Environment.isExternalStorageManager reads this app op). */
    private fun setFileAccess(granted: Boolean) {
        ShadowEnvironment.addExternalDir("sdcard") // it asks about the first external folder, and Robolectric has none
        shadowOf(app.getSystemService(AppOpsManager::class.java)).setMode(
            "android:manage_external_storage", app.applicationInfo.uid, app.packageName,
            if (granted) AppOpsManager.MODE_ALLOWED else AppOpsManager.MODE_ERRORED,
        )
    }

    private fun show(access: Boolean, playback: PlaybackConnection = FakePlayback(), songs: List<Song> = listOf(song)) {
        setFileAccess(access)
        startTestKoin(app, songs = songs, playback = playback)
        compose.setContent {
            SonoraTheme {
                val snackbar = remember { SnackbarHostState() }
                val actions = rememberSongActionsState()
                Column {
                    TextButton(onClick = { actions.show(song) }) { Text("open") }
                    SnackbarHost(snackbar)
                }
                SongActionsHost(actions, snackbar)
            }
        }
        compose.onNodeWithText("open").performClick()
        waitFor(app.getString(R.string.sheets_actions_info))
    }

    private fun waitFor(text: String) = compose.waitUntilAtLeastOneExists(hasText(text), 5_000)

    private fun tapDelete() =
        compose.onNodeWithText(app.getString(R.string.fileops_action_delete)).performScrollTo().performClick()

    @Test fun addedToQueueStaysAfterTheMenuCloses() {
        show(access = false)
        compose.onNodeWithText(app.getString(R.string.sheets_actions_add_to_queue)).performClick()
        compose.waitUntilDoesNotExist(hasText(app.getString(R.string.sheets_actions_info)), 5_000)
        compose.onNodeWithText(app.getString(R.string.sheets_actions_snack_queued, "Tune")).assertExists()
    }

    @Test fun deleteAsksFirstAndUndoBringsTheFileBack() {
        show(access = true)
        tapDelete()
        waitFor(app.resources.getQuantityString(R.plurals.fileops_delete_title, 1, 1))
        assertTrue("nothing is deleted before the confirmation", file.exists())
        compose.onNodeWithText(app.getString(R.string.fileops_delete_confirm)).performClick()
        waitFor(app.resources.getQuantityString(R.plurals.fileops_deleted, 1, 1))
        assertFalse(file.exists())
        compose.onNodeWithText(app.getString(R.string.fileops_undo)).performClick()
        waitFor(app.getString(R.string.fileops_trash_restored))
        assertEquals("audio", file.readText())
    }

    @Test fun cancellingTheConfirmationKeepsTheFile() {
        show(access = true)
        tapDelete()
        waitFor(app.getString(R.string.cancel))
        compose.onNodeWithText(app.getString(R.string.cancel)).performClick()
        compose.waitForIdle()
        assertTrue(file.exists())
    }

    @Test fun deletingTakesEveryQueueEntryAlongAndUndoPutsThemBack() {
        val other = testSong(2, "Other")
        val base = FakePlayback(current = other)
        base.queue.value = QueueUiState(listOf(QueueItemUi(10, song), QueueItemUi(11, other), QueueItemUi(12, song)), 1)
        val playback = QueuePlayback(base)
        show(access = true, playback = playback, songs = listOf(song, other))
        tapDelete()
        waitFor(app.getString(R.string.fileops_delete_confirm))
        compose.onNodeWithText(app.getString(R.string.fileops_delete_confirm)).performClick()
        waitFor(app.resources.getQuantityString(R.plurals.fileops_deleted, 1, 1))
        assertEquals(listOf(11L), playback.uids)
        compose.onNodeWithText(app.getString(R.string.fileops_undo)).performClick()
        waitFor(app.getString(R.string.fileops_trash_restored))
        assertEquals(listOf(1L to 0, 1L to 2), playback.inserted)
    }

    /** The song leaves the queue before the library forgets it, or Now Playing would close while it plays on. */
    @Test fun hidingTakesTheSongOutOfTheQueueAndUndoPutsItBack() {
        val other = testSong(2, "Other")
        val base = FakePlayback(current = song)
        base.queue.value = QueueUiState(listOf(QueueItemUi(10, song), QueueItemUi(11, other), QueueItemUi(12, song)), 0)
        val hidden = { runBlocking { get<SettingsRepository>(SettingsRepository::class.java).hiddenSongPaths.first() } }
        val hiddenAtRemoval = mutableListOf<Set<String>>()
        val playback = QueuePlayback(base) { hiddenAtRemoval += hidden() }
        show(access = false, playback = playback, songs = listOf(song, other))
        compose.onNodeWithText(app.getString(R.string.hide_song_action)).performScrollTo().performClick()
        waitFor(app.getString(R.string.hide_song_undo))
        assertEquals(listOf(11L), playback.uids)
        assertEquals(listOf(emptySet<String>(), emptySet()), hiddenAtRemoval)
        assertEquals(setOf(song.filePath), hidden())
        compose.onNodeWithText(app.getString(R.string.hide_song_undo)).performClick()
        compose.waitUntil(5_000) { playback.inserted.size == 2 }
        assertEquals(listOf(1L to 0, 1L to 2), playback.inserted)
        assertEquals(emptySet<String>(), hidden())
    }

    @Test fun withoutFileAccessDeleteExplainsAndChangesNothing() {
        show(access = false)
        tapDelete()
        waitFor(app.getString(R.string.storage_access_title))
        assertTrue(file.exists())
    }

    @Test fun thePlayingSongCannotBeDeleted() {
        show(access = true, playback = FakePlayback(current = song))
        tapDelete()
        waitFor(app.getString(R.string.fileops_playing_now))
        compose.onNodeWithText(app.getString(R.string.fileops_delete_confirm)).assertDoesNotExist()
        assertTrue(file.exists())
    }
}
