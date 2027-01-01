// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin

import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.os.LocaleList
import androidx.test.core.app.ApplicationProvider
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotSame
import kotlin.test.assertSame

/** The language chosen for the app alone, which Android keeps from a keyboard. */
@RunWith(RobolectricTestRunner::class)
class AppLanguageTest {
    /** Like the application context of a keyboard's process, it is in the phone's language. */
    private val keyboard: Context = ApplicationProvider.getApplicationContext()
    private var chosen = ""
    private var asked = 0
    private val language = AppLanguage { asked++; LocaleList.forLanguageTags(chosen) }

    private fun resources() = language.resources(keyboard, keyboard.resources)

    @Test fun `the keyboard speaks the language chosen for its app`() {
        chosen = "cs-CZ"
        assertEquals("Další", resources().getString(R.string.tactus_more))
        assertEquals("cs-CZ,en-US", resources().configuration.locales.toLanguageTags())
    }

    @Test fun `the system is what knows the choice`() {
        keyboard.getSystemService(LocaleManager::class.java).applicationLocales = LocaleList.forLanguageTags("cs-CZ")
        assertEquals("Další", AppLanguage().resources(keyboard, keyboard.resources).getString(R.string.tactus_more))
    }

    @Test fun `nothing is made anew while the choice stays`() {
        assertSame(keyboard.resources, resources(), "nothing is chosen")
        chosen = "cs"
        assertSame(keyboard.resources, resources(), "the system was asked without need")
        language.refresh(keyboard)
        val czech = resources()
        assertSame(czech, resources(), "the keyboard would be built again at every start")
        assertEquals(2, asked)
        chosen = "de"
        language.refresh(keyboard)
        assertNotSame(czech, resources())
        chosen = ""
        language.refresh(keyboard)
        assertSame(keyboard.resources, resources())
    }

    @Test fun `turning the phone or going dark reaches the translated texts too`() {
        chosen = "cs"
        val before = resources()
        val turned = Configuration(keyboard.resources.configuration).apply {
            orientation = Configuration.ORIENTATION_LANDSCAPE
            uiMode = Configuration.UI_MODE_NIGHT_YES
        }
        val after = language.resources(keyboard, keyboard.createConfigurationContext(turned).resources)
        assertNotSame(before, after)
        assertEquals(Configuration.ORIENTATION_LANDSCAPE, after.configuration.orientation)
        assertEquals(Configuration.UI_MODE_NIGHT_YES, after.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK)
        assertEquals("cs", after.configuration.locales[0].language)
    }
}
