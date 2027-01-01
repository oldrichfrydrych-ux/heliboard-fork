// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.os.Process
import androidx.test.core.app.ApplicationProvider
import org.junit.runner.RunWith
import org.mockito.Mockito
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowProcess
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The receiver ends the process when this is not the keyboard in use, to save memory. Since Android
 * delivers the boot broadcast when a force-stopped app is opened again, that process can be the one
 * showing the settings, which then closed under the user's finger.
 */
@RunWith(RobolectricTestRunner::class)
class SystemBroadcastReceiverTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @BeforeTest fun clear() = ShadowProcess.clearKilledProcesses()

    @Test fun theProcessEndsWhenNothingUsesIt() {
        receive()
        assertTrue(ShadowProcess.wasKilled(Process.myPid()))
    }

    @Test fun theProcessStaysWhileTheSettingsAreOpen() {
        openTask(activities = 1)
        receive()
        assertFalse(ShadowProcess.wasKilled(Process.myPid()), "the settings were closed")
    }

    @Test fun aTaskThatHasNothingLeftInItIsNotOpen() {
        openTask(activities = 0)
        receive()
        assertTrue(ShadowProcess.wasKilled(Process.myPid()))
    }

    private fun receive() =
        SystemBroadcastReceiver().onReceive(context, Intent(Intent.ACTION_BOOT_COMPLETED))

    private fun openTask(activities: Int) {
        val task = Mockito.mock(ActivityManager.AppTask::class.java)
        val info = ActivityManager.RecentTaskInfo().apply { numActivities = activities }
        Mockito.`when`(task.taskInfo).thenReturn(info)
        shadowOf(context.getSystemService(ActivityManager::class.java)).setAppTasks(listOf(task))
    }
}
