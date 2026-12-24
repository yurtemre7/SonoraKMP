package de.yurtemre.sonora.alarm

import android.app.AlarmManager
import android.app.Application
import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import de.yurtemre.sonora.shared.alarm.Alarm
import de.yurtemre.sonora.shared.alarm.AlarmsData
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Since Android 12, setAlarmClock throws without one of these; Android 17 also mutes the alarm without them. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class AlarmPermissionTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()

    private fun requested() =
        app.packageManager.getPackageInfo(app.packageName, PackageManager.GET_PERMISSIONS).requestedPermissions.orEmpty().toList()

    @Test @Config(sdk = [35]) fun exactAlarmsAreAllowedFromAndroid13() {
        assertTrue("android.permission.USE_EXACT_ALARM" in requested())
    }

    @Test @Config(sdk = [31]) fun exactAlarmsAreAllowedOnAndroid12() {
        assertTrue("android.permission.SCHEDULE_EXACT_ALARM" in requested())
    }

    @Test @Config(sdk = [35]) fun anAlarmIsSetAsTheNextAlarmClock() {
        val file = File(app.cacheDir, "alarms-test.json").apply { delete() }
        val store = AlarmStore(file).apply { update { AlarmsData(alarms = listOf(Alarm("a", 7, 0))) } }
        val next = AlarmScheduler(app, store).reschedule()
        val armed = shadowOf(app.getSystemService(AlarmManager::class.java)).nextScheduledAlarm
        assertNotNull(armed?.alarmClockInfo)
        assertEquals(next?.atMs, armed?.alarmClockInfo?.triggerTime)
    }
}
