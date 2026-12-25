package de.yurtemre.sonora

import android.app.Application
import android.content.ComponentName
import android.content.pm.PackageManager
import androidx.startup.InitializationProvider
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** WorkManager must not start with the process; then the app has to supply its configuration, or every job fails. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class WorkManagerStartTest {
    @Test fun workManagerStartsOnDemand() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val startup = app.packageManager
            .getProviderInfo(ComponentName(app, InitializationProvider::class.java), PackageManager.GET_META_DATA).metaData
        assertTrue(startup.containsKey("androidx.lifecycle.ProcessLifecycleInitializer")) // the others stay
        assertFalse(startup.containsKey("androidx.work.WorkManagerInitializer"))
        assertTrue(Configuration.Provider::class.java.isAssignableFrom(SonoraApplication::class.java))
    }
}
