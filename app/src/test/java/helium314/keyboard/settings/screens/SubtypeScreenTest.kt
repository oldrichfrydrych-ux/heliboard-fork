// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.settings.screens

import android.os.Looper
import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import helium314.keyboard.latin.LatinIME
import helium314.keyboard.latin.utils.Theme
import helium314.keyboard.settings.SettingsContainer
import helium314.keyboard.settings.SettingsActivity
import helium314.keyboard.latin.settings.SettingsSubtype
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Opening a language from the language list.
 *
 * `SearchScreen` gained a `header` parameter after `content`, and this screen passed its body as a
 * trailing lambda. The compiler moved the body to the new last parameter without a word, so the
 * whole scrolling screen became one item of a `LazyColumn` and Compose threw "Vertically scrollable
 * component was measured with an infinity maximum height constraints". That is the crash report of
 * 2026-12-22. Laying the screen out is all it takes to catch it.
 */
@RunWith(RobolectricTestRunner::class)
class SubtypeScreenTest {

    @Test fun `the screen for one language can be laid out`() {
        Robolectric.setupService(LatinIME::class.java)
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        SettingsActivity.settingsContainer = SettingsContainer(activity)
        activity.setContent {
            Theme { SubtypeScreen(SettingsSubtype(Locale.ENGLISH, "")) { } }
        }
        shadowOf(Looper.getMainLooper()).idle()

        val root = activity.findViewById<View>(android.R.id.content)
        root.measure(
            View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(2400, View.MeasureSpec.EXACTLY),
        )
        root.layout(0, 0, 1080, 2400)
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(root.height > 0)
    }
}
