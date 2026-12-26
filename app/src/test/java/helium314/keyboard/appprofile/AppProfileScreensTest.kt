// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.appprofile

import android.content.Context
import android.os.Looper
import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.core.content.edit
import androidx.test.core.app.ApplicationProvider
import helium314.keyboard.appprofile.settings.AppProfileScreen
import helium314.keyboard.appprofile.settings.AppsScreen
import helium314.keyboard.appprofile.settings.describe
import helium314.keyboard.latin.LatinIME
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.Theme
import helium314.keyboard.latin.utils.prefs
import helium314.keyboard.settings.SettingsActivity
import helium314.keyboard.settings.SettingsContainer
import helium314.keyboard.suggestionoverride.SuggestionOverride
import helium314.keyboard.theming.perapp.AppThemes
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** That both screens can be laid out, empty and full, and what the list says about an app. */
@RunWith(RobolectricTestRunner::class)
class AppProfileScreensTest {
    private val context get() = ApplicationProvider.getApplicationContext<Context>()

    @AfterTest fun tearDown() = context.prefs().edit { clear() }

    private fun fill() {
        AppThemes.setThemeFor(context, "mail", night = false, themeName = "Ink")
        SuggestionOverride.setForcedApps(context, listOf("mail"))
        context.prefs().edit {
            putInt(AppProfile.PREF_HEIGHT_PREFIX + "mail", 85)
            putString(AppProfile.PREF_PINNED_PREFIX + "mail", "COPY:true")
            putString(AppProfile.PREF_FOLDER_PREFIX + "mail", "Práce")
            putBoolean(Settings.PREF_SAVE_SUBTYPE_PER_APP, true)
            putString(Settings.PREF_SAVED_APP_SUBTYPE_PREFIX + "mail", "cs§KeyboardLayoutSet=MAIN:qwertz")
        }
    }

    private fun layOut(screen: @Composable () -> Unit) {
        Robolectric.setupService(LatinIME::class.java)
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        SettingsActivity.settingsContainer = SettingsContainer(activity)
        activity.setContent { Theme { screen() } }
        shadowOf(Looper.getMainLooper()).idle()
        val root = activity.findViewById<View>(android.R.id.content)
        root.measure(
            View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(2400, View.MeasureSpec.EXACTLY),
        )
        root.layout(0, 0, 1080, 2400)
        assertTrue(root.height > 0)
    }

    @Test fun `the empty list can be laid out`() = layOut { AppsScreen { } }
    @Test fun `the filled list can be laid out`() { fill(); layOut { AppsScreen { } } }
    @Test fun `an app without a profile can be laid out`() = layOut { AppProfileScreen("mail") { } }
    @Test fun `an app with everything can be laid out`() { fill(); layOut { AppProfileScreen("mail") { } } }

    @Test fun `the list says what differs`() {
        assertEquals("Suggestions forced", AppProfileSummary(forcedSuggestions = true).describe(context))
        assertEquals(
            "Theme, height 85 %, pinned keys, folder Práce, suggestions forced",
            AppProfileSummary(true, 85, true, "Práce", true).describe(context),
        )
    }

    /** The phone reads British English and Czech, never the default file alone. */
    @Test fun `every language file this app is read in has every string`() {
        fun names(dir: String) = Regex("""name="((?:app_profile|theming_per_app)[^"]*)"""")
            .findAll(File("src/main/res/$dir/strings.xml").readText()).map { it.groupValues[1] }.toSet()
        val all = names("values")
        for (dir in listOf("values-cs", "values-en-rGB", "values-en-rAU", "values-en-rCA", "values-en-rIN"))
            assertEquals(emptySet(), all - names(dir) - "theming_per_app_count", dir)
    }
}
