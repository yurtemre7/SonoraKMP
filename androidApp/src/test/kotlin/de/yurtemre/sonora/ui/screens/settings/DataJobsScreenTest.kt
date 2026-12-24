package de.yurtemre.sonora.ui.screens.settings

import android.app.Application
import android.net.Uri
import android.os.Looper
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.core.app.ActivityOptionsCompat
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration as WorkConfiguration
import androidx.work.WorkManager
import de.yurtemre.sonora.MainActivity
import de.yurtemre.sonora.R
import de.yurtemre.sonora.platform.DataJobs
import de.yurtemre.sonora.shared.repo.api.BackupExportResult
import de.yurtemre.sonora.shared.repo.api.BackupRepository
import de.yurtemre.sonora.shared.repo.api.BackupRestoreResult
import de.yurtemre.sonora.shared.repo.api.LibraryRepository
import de.yurtemre.sonora.testing.FakeLibrary
import de.yurtemre.sonora.testing.startTestKoin
import de.yurtemre.sonora.ui.screens.gate.GateHost
import de.yurtemre.sonora.ui.screens.settings.backup.SettingsBackupRoute
import de.yurtemre.sonora.ui.screens.settings.data.SettingsDataRoute
import de.yurtemre.sonora.ui.theme.SonoraTheme
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.GlobalContext
import org.koin.core.context.loadKoinModules
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** D-140: a backup, a restore and *Delete all data* go on when the screen that started them is gone, and say how they ended. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w411dp-h891dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DataJobsScreenTest {
    @get:Rule val compose = createComposeRule()
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val gate = CompletableDeferred<Unit>()
    private val started = CompletableDeferred<Unit>()

    /** Waits at the gate, like a large backup. */
    private inner class SlowBackup : BackupRepository {
        override suspend fun export(uri: String): BackupExportResult = pass(BackupExportResult.Success)
        override suspend fun restore(uri: String): BackupRestoreResult = pass(BackupRestoreResult.Success(3, 5, 0, false))
    }

    private suspend fun <T> pass(result: T): T {
        started.complete(Unit)
        gate.await()
        return result
    }

    /** The system file picker, answering at once. */
    private val picker = object : ActivityResultRegistryOwner {
        override val activityResultRegistry = object : ActivityResultRegistry() {
            override fun <I, O> onLaunch(requestCode: Int, contract: ActivityResultContract<I, O>, input: I, options: ActivityOptionsCompat?) {
                @Suppress("UNCHECKED_CAST")
                dispatchResult(requestCode, Uri.parse("content://backup") as O)
            }
        }
    }

    private var shown by mutableStateOf(true)

    @Before fun setUp() {
        if (!WorkManager.isInitialized()) WorkManager.initialize(app, WorkConfiguration.Builder().build())
        startTestKoin(app)
        loadKoinModules(module {
            single<BackupRepository> { SlowBackup() }
            single<LibraryRepository> {
                object : LibraryRepository by FakeLibrary(emptyList()) {
                    override suspend fun clearAll() = pass(Unit)
                }
            }
        })
        compose.setContent {
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides picker) {
                SonoraTheme { if (shown) content() }
            }
        }
    }

    @After fun tearDown() = stopKoin()

    private var content: @Composable () -> Unit by mutableStateOf({})

    /** The wipe also works on the main thread, which has to run meanwhile. */
    private fun waitUntil(condition: () -> Boolean) = compose.waitUntil(10_000) {
        shadowOf(Looper.getMainLooper()).idle()
        condition()
    }

    /** Leaves the screen while the work is running, lets it finish, and opens the screen again. */
    private fun leaveAndReturn() {
        waitUntil { started.isCompleted }
        shown = false
        compose.waitForIdle()
        gate.complete(Unit)
        compose.waitForIdle()
        shown = true
    }

    @Test fun aRestoreGoesOnWithoutItsScreen() {
        content = { SettingsBackupRoute({}) }
        compose.onNodeWithText("Restore a backup").performClick()
        compose.onNodeWithText("Restore").performClick()
        leaveAndReturn()
        compose.waitUntilAtLeastOneExists(hasText("5 favorite songs", substring = true), 10_000)
    }

    @Test fun anExportGoesOnWithoutItsScreen() {
        content = { SettingsBackupRoute({}) }
        compose.onNodeWithText("Export a backup").performClick()
        leaveAndReturn()
        compose.waitUntilAtLeastOneExists(hasText("Backup saved", substring = true), 10_000)
    }

    @Test fun deletingAllDataGoesOnWithoutItsScreen() {
        // One of the last things to go, long after the library.
        val identity = File(app.filesDir, "device_sync/device_id").apply { parentFile?.mkdirs(); writeText("me") }
        content = { SettingsDataRoute({}) }
        compose.onNodeWithText("Reset the app").performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        compose.onNodeWithText("Wipe everything").performClick()
        leaveAndReturn()
        waitUntil { !identity.exists() }
    }

    @Test fun thePhoneTurnedWhileEverythingIsDeletedWaitsAndThenStartsOver() {
        GlobalContext.get().get<DataJobs>().wipe()
        waitUntil { started.isCompleted }
        content = { GateHost {} } // the new activity; the settings are gone already, the rest is not
        val loading = app.getString(R.string.gate_loading)
        compose.waitUntilAtLeastOneExists(hasContentDescription(loading), 10_000)
        assertNull(shadowOf(app).peekNextStartedActivity())
        gate.complete(Unit)
        waitUntil { shadowOf(app).peekNextStartedActivity() != null }
        assertEquals(MainActivity::class.java.name, shadowOf(app).nextStartedActivity.component?.className)
    }
}
