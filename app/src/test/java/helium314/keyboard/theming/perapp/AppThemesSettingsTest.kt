// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.theming.perapp

import android.content.Context
import android.text.InputType
import android.view.inputmethod.EditorInfo
import helium314.keyboard.ShadowInputMethodManager2
import helium314.keyboard.ShadowInputMethodService
import helium314.keyboard.ShadowLocaleManagerCompat
import helium314.keyboard.latin.InputAttributes
import helium314.keyboard.latin.LatinIME
import helium314.keyboard.latin.ShadowFacilitator2
import helium314.keyboard.latin.ShadowHandler
import helium314.keyboard.latin.ShadowKeyboardSwitcher
import helium314.keyboard.latin.settings.Settings
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Locale
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * Where the current app is recorded.
 *
 * Goes through the real `InputAttributes` and the real `SettingsValues`, as
 * [helium314.keyboard.suggestionoverride.SuggestionOverrideSettingsTest] does and for the same kind
 * of reason: what is asserted is not what [AppThemes.rememberApp] does with a package, but that the
 * constructor which builds the keyboard's colours hands it the right one -- and hands it nothing
 * when the field being focused belongs to the keyboard itself.
 */
@RunWith(RobolectricTestRunner::class)
@Config(shadows = [
    ShadowLocaleManagerCompat::class,
    ShadowInputMethodManager2::class,
    ShadowInputMethodService::class,
    ShadowKeyboardSwitcher::class,
    ShadowHandler::class,
    ShadowFacilitator2::class,
])
class AppThemesSettingsTest {
    private val latinIME = Robolectric.setupService(LatinIME::class.java)
    private val ctx: Context get() = latinIME

    @BeforeTest fun setUp() {
        AppThemes.rememberApp(null, ctx.packageName)
    }

    private fun load(packageName: String?) {
        val editorInfo = EditorInfo().also {
            it.inputType = InputType.TYPE_CLASS_TEXT
            it.packageName = packageName
        }
        Settings.getInstance().loadSettings(
            ctx, Locale.ENGLISH, InputAttributes(editorInfo, false, ctx.packageName)
        )
    }

    @Test fun theAppBeingTypedInBecomesTheCurrentApp() {
        load("cz.mafra.jizdnirady")
        assertEquals("cz.mafra.jizdnirady", AppThemes.current)
    }

    /** Review Focus 3: typing into the keyboard's own settings must not leave the previous app's
     *  theme on the keyboard drawn over them. */
    @Test fun theKeyboardsOwnFieldsClearTheCurrentApp() {
        load("cz.mafra.jizdnirady")
        load(ctx.packageName)
        assertNull(AppThemes.current)
    }

    @Test fun aFieldWithNoPackageClearsTheCurrentApp() {
        load("cz.mafra.jizdnirady")
        load(null)
        assertNull(AppThemes.current)
    }
}
