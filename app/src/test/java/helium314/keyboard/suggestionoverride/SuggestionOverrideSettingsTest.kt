// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.suggestionoverride

import android.content.Context
import android.text.InputType
import android.view.inputmethod.EditorInfo
import androidx.core.content.edit
import helium314.keyboard.ShadowInputMethodManager2
import helium314.keyboard.ShadowInputMethodService
import helium314.keyboard.ShadowLocaleManagerCompat
import helium314.keyboard.latin.InputAttributes
import helium314.keyboard.latin.LatinIME
import helium314.keyboard.latin.ShadowFacilitator2
import helium314.keyboard.latin.ShadowHandler
import helium314.keyboard.latin.ShadowKeyboardSwitcher
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.ToolbarMode
import helium314.keyboard.latin.utils.prefs
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Locale
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The override list as `SettingsValues` reads it.
 *
 * These go through the real `InputAttributes` and the real `SettingsValues`, not through
 * [SuggestionOverride.isForced], because what is being asserted is where the list sits in upstream's
 * gating: `mMayOverrideShowingSuggestions` must still win over the list for a password or non-text
 * field. That guarantee lives in `SettingsValues`, so it is tested there.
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
class SuggestionOverrideSettingsTest {
    private val latinIME = Robolectric.setupService(LatinIME::class.java)
    private val ctx: Context get() = latinIME

    private val idos = "cz.mafra.jizdnirady"
    private val noSuggestions = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS

    @BeforeTest fun setUp() {
        // The strip has to be reachable at all, and the global switch has to be off -- the whole
        // point of the list is that it works without it.
        ctx.prefs().edit {
            putBoolean(Settings.PREF_SHOW_SUGGESTIONS, true)
            putBoolean(Settings.PREF_ALWAYS_SHOW_SUGGESTIONS, false)
            putString(Settings.PREF_TOOLBAR_MODE, ToolbarMode.SUGGESTION_STRIP.name)
        }
        setForcedApps(emptyList())
    }

    private fun setForcedApps(apps: Collection<String>) = SuggestionOverride.setForcedApps(ctx, apps)

    private fun load(inputType: Int, packageName: String) {
        val editorInfo = EditorInfo().also {
            it.inputType = inputType
            it.packageName = packageName
        }
        Settings.getInstance().loadSettings(
            ctx, Locale.ENGLISH, InputAttributes(editorInfo, false, ctx.packageName)
        )
    }

    @Test fun `a listed app gets suggestions in a field that declines them`() {
        setForcedApps(listOf(idos))
        load(noSuggestions, idos)
        assertTrue(Settings.getValues().needsToLookupSuggestions())
    }

    @Test fun `an unlisted app still gets none`() {
        setForcedApps(listOf(idos))
        load(noSuggestions, "org.mozilla.firefox")
        assertFalse(Settings.getValues().needsToLookupSuggestions())
    }

    @Test fun `an empty list changes nothing`() {
        setForcedApps(emptyList())
        load(noSuggestions, idos)
        assertFalse(Settings.getValues().needsToLookupSuggestions())
    }

    // The web-edit-text exception exists because the global switch is indiscriminate. A named app
    // is not.
    @Test fun `a listed app gets suggestions in a web edit field too`() {
        setForcedApps(listOf(idos))
        load(noSuggestions or InputType.TYPE_TEXT_VARIATION_WEB_EDIT_TEXT, idos)
        assertTrue(Settings.getValues().needsToLookupSuggestions())
    }

    // Review Focus 3: the one unrecoverable failure. The user named the app, not every field in it.
    @Test fun `a listed app's password field is never overridden`() {
        setForcedApps(listOf(idos))
        load(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD, idos)
        assertFalse(Settings.getValues().needsToLookupSuggestions())
    }

    @Test fun `a listed app's visible password field is never overridden`() {
        setForcedApps(listOf(idos))
        load(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD, idos)
        assertFalse(Settings.getValues().needsToLookupSuggestions())
    }

    // Review Focus 4: mMayOverrideShowingSuggestions is false off TYPE_CLASS_TEXT; the gate wins.
    @Test fun `a listed app's number field is not overridden`() {
        setForcedApps(listOf(idos))
        load(InputType.TYPE_CLASS_NUMBER, idos)
        assertFalse(Settings.getValues().needsToLookupSuggestions())
    }

    // Review Focus 5: deselecting the last app must clear the string, not leave the old one.
    @Test fun `clearing the selection stores an empty list`() {
        setForcedApps(listOf(idos, "org.mozilla.firefox"))
        setForcedApps(emptyList())
        assertTrue(SuggestionOverride.forcedApps(ctx.prefs()).isEmpty())
        load(noSuggestions, idos)
        assertFalse(Settings.getValues().needsToLookupSuggestions())
    }
}
