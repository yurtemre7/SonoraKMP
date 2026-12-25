package de.yurtemre.sonora

import android.app.Activity
import android.app.Application
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Choreographer
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.AndroidUiFrameClock
import androidx.compose.ui.platform.compositionContext
import androidx.compose.ui.platform.createLifecycleAwareWindowRecomposer
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.test.core.app.ApplicationProvider
import de.yurtemre.sonora.testing.startTestKoin
import de.yurtemre.sonora.ui.screens.gate.SplashHold
import java.time.Duration
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.loadKoinModules
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The first frame of the real MainActivity: nothing is drawn while the settings (theme, start page) are still being read. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class StartFrameTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val read = CompletableDeferred<Unit>()

    @Before fun setUp() {
        startTestKoin(app)
        loadKoinModules(module {
            single<DataStore<Preferences>> {
                object : DataStore<Preferences> {
                    override val data: Flow<Preferences> = flow { read.await(); emit(emptyPreferences()) }
                    override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences) = transform(emptyPreferences())
                }
            }
        })
        // Compose's own dispatcher is one per process and does not survive Robolectric's looper reset between tests.
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityCreated(activity: Activity, state: Bundle?) {
                val decor = activity.window.decorView
                decor.compositionContext = decor.createLifecycleAwareWindowRecomposer(
                    Dispatchers.Main + AndroidUiFrameClock(Choreographer.getInstance()), (activity as ComponentActivity).lifecycle,
                )
            }
            override fun onActivityStarted(activity: Activity) {}
            override fun onActivityResumed(activity: Activity) {}
            override fun onActivityPaused(activity: Activity) {}
            override fun onActivityStopped(activity: Activity) {}
            override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) {}
            override fun onActivityDestroyed(activity: Activity) {}
        })
    }

    @After fun tearDown() {
        // Work Compose still has waiting would be lost with the looper's queue, and its dispatcher then waits for it in every later test.
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500))
        stopKoin()
    }

    /** Whether the splash screen still keeps the window from drawing its next frame. */
    private fun held(activity: Activity): Boolean =
        activity.findViewById<View>(android.R.id.content).viewTreeObserver.dispatchOnPreDraw()

    private fun descriptions(activity: Activity): List<String> {
        fun views(v: View): List<View> = listOf(v) + if (v is ViewGroup) (0 until v.childCount).flatMap { views(v.getChildAt(it)) } else emptyList()
        fun nodes(n: SemanticsNode): List<SemanticsNode> = listOf(n) + n.children.flatMap(::nodes)
        return views(activity.window.decorView).filterIsInstance<RootForTest>()
            .flatMap { nodes(it.semanticsOwner.rootSemanticsNode) }
            .flatMap { it.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() }
    }

    /** The first frame the window may draw: when, and what the app shows by then. */
    private class FirstFrame(val ms: Long, val descriptions: List<String>)

    private fun launch(): FirstFrame {
        val start = SystemClock.uptimeMillis()
        val main = Handler(Looper.getMainLooper())
        var first: FirstFrame? = null
        Robolectric.buildActivity(MainActivity::class.java).use { c ->
            main.post(object : Runnable {
                override fun run() {
                    Snapshot.sendApplyNotifications() // see setUp: Compose's own does not arrive either
                    if (c.get().window.decorView.isAttachedToWindow && !held(c.get())) {
                        first = FirstFrame(SystemClock.uptimeMillis() - start, descriptions(c.get()))
                    } else main.postDelayed(this, 16)
                }
            })
            c.setup()
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(SplashHold.MAX_MS + 500))
        }
        return checkNotNull(first) { "never drawn" }
    }

    @Test fun nothingIsDrawnBeforeTheSettingsAreRead() {
        Handler(Looper.getMainLooper()).postDelayed({ read.complete(Unit) }, 300)
        val first = launch()
        assertTrue("first frame after ${first.ms} ms", first.ms in 300..<SplashHold.MAX_MS)
        assertFalse(app.getString(R.string.gate_loading) in first.descriptions)
    }

    @Test fun aSlowStartIsShownAfterAll() {
        val first = launch()
        assertTrue("first frame after ${first.ms} ms", first.ms in SplashHold.MAX_MS..<SplashHold.MAX_MS + 500)
        assertTrue(app.getString(R.string.gate_loading) in first.descriptions)
    }
}
