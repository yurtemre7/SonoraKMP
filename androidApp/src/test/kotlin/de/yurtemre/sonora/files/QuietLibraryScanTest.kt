package de.yurtemre.sonora.files

import android.Manifest
import android.app.Application
import androidx.test.core.app.ApplicationProvider
import de.yurtemre.sonora.shared.repo.api.LibraryRepository
import de.yurtemre.sonora.shared.repo.api.SyncOutcome
import de.yurtemre.sonora.shared.settings.SettingsRepository
import de.yurtemre.sonora.testing.FakeLibrary
import de.yurtemre.sonora.testing.startTestKoin
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.GlobalContext
import org.koin.core.context.stopKoin
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** LIB-30: when opening the app looks for new music, and when it must not. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class QuietLibraryScanTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val settings get() = GlobalContext.get().get<SettingsRepository>()
    private var looked = 0
    private var gate: CompletableDeferred<Unit>? = null
    private val library = object : LibraryRepository by FakeLibrary(emptyList()) {
        override suspend fun syncIfChanged(): SyncOutcome? {
            looked++
            gate?.await()
            return null
        }
    }

    @Before fun setUp() {
        startTestKoin(app)
        shadowOf(app).grantPermissions(Manifest.permission.READ_MEDIA_AUDIO)
        runBlocking { settings.setOnboardingCompleted(true); settings.setScanFolder("/storage/emulated/0/Music", null) }
    }
    @After fun tearDown() = stopKoin()

    private fun open(syncing: Boolean = false, times: Int = 1) = runBlocking {
        val scope = CoroutineScope(coroutineContext + Job())
        val scan = QuietLibraryScan(app, settings, library, { syncing }, scope)
        repeat(times) { scan.start(delayMs = 0) }
        gate?.complete(Unit)
        scope.coroutineContext[Job]!!.children.forEach { it.join() }
    }

    @Test fun looksWhenTheAppOpens() { open(); assertEquals(1, looked) }
    @Test fun turningThePhoneDoesNotStartASecondLook() { gate = CompletableDeferred(); open(times = 3); assertEquals(1, looked) }
    /** Else the scan would list the moved songs as new ones, without anything the user attached to them. */
    @Test fun aMoveThatWasCutOffIsSettledFirst() = runBlocking {
        val scope = CoroutineScope(coroutineContext + Job())
        var lookedBefore = -1
        QuietLibraryScan(app, settings, library, { false }, scope, settleMoves = { lookedBefore = looked }).start(delayMs = 0)
        scope.coroutineContext[Job]!!.children.forEach { it.join() }
        assertEquals(0, lookedBefore)
        assertEquals(1, looked)
    }

    @Test fun notDuringADeviceSync() { open(syncing = true); assertEquals(0, looked) }

    @Test fun notBeforeTheSetupIsDone() {
        runBlocking { settings.setOnboardingCompleted(false) }
        open()
        assertEquals(0, looked)
    }

    @Test fun notWithoutThePermission() {
        shadowOf(app).denyPermissions(Manifest.permission.READ_MEDIA_AUDIO)
        open()
        assertEquals(0, looked)
    }
}
