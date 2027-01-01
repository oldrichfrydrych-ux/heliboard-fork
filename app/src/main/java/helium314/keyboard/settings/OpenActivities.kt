// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.settings

import android.app.ActivityManager
import android.content.Context

/** Whether this app has a screen of its own open. */
object OpenActivities {

    /**
     * Asked of the system and not of our own activities, because it is asked by a broadcast that can
     * arrive before the activity the process was started for has been created.
     */
    @JvmStatic
    fun any(context: Context): Boolean = try {
        context.getSystemService(ActivityManager::class.java).appTasks.any { (it.taskInfo?.numActivities ?: 0) > 0 }
    } catch (_: RuntimeException) {
        false // a task that ended between the two calls
    }
}
