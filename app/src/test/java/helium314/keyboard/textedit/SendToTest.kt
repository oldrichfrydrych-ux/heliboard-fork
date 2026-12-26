// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.textedit

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import androidx.test.core.app.ApplicationProvider
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class SendToTest {

    private val context = ApplicationProvider.getApplicationContext<Application>()

    private fun install(name: String) {
        val activity = ComponentName(name, "$name.Main")
        shadowOf(context.packageManager).run {
            addActivityIfNotPresent(activity)
            addIntentFilterForActivity(activity, IntentFilter(Intent.ACTION_SEND).apply {
                addCategory(Intent.CATEGORY_DEFAULT)
                addDataType("text/plain")
            })
        }
    }

    @Test fun `an app that is not there is not offered`() {
        install("com.example.other")
        assertFalse(SendTo.TASK.isInstalled(context))
        assertNull(SendTo.TASK.intent(context, "koupit mléko"))
    }

    @Test fun `the text goes to that app alone`() {
        install("cz.olda.tasks")
        val intent = SendTo.TASK.intent(context, "koupit mléko")!!
        assertEquals("cz.olda.tasks", intent.`package`)
        assertEquals("koupit mléko", intent.getStringExtra(Intent.EXTRA_TEXT))
        assertEquals("text/plain", intent.type)
        assertFalse(SendTo.EVENT.isInstalled(context))
    }

    @Test fun `the debug version only takes over where there is no other`() {
        install("cz.olda.doday.debug")
        assertTrue(SendTo.EVENT.isInstalled(context))
        assertEquals("cz.olda.doday.debug", SendTo.EVENT.intent(context, "a")!!.`package`)
        install("cz.olda.doday")
        assertEquals("cz.olda.doday", SendTo.EVENT.intent(context, "a")!!.`package`)
    }
}
