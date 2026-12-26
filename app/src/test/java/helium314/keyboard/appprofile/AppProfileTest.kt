// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.appprofile

import android.content.Context
import androidx.core.content.edit
import androidx.test.core.app.ApplicationProvider
import helium314.keyboard.backup.BackupKeys
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.ToolbarKey
import helium314.keyboard.latin.utils.addPinnedKey
import helium314.keyboard.latin.utils.getPinnedToolbarKeys
import helium314.keyboard.latin.utils.prefs
import helium314.keyboard.latin.utils.removePinnedKey
import helium314.keyboard.latin.utils.upgradeToolbarPrefs
import helium314.keyboard.suggestionoverride.SuggestionOverride
import helium314.keyboard.theming.perapp.AppThemes
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What is stored for one app, and what applies while it is the one being typed in. */
@RunWith(RobolectricTestRunner::class)
class AppProfileTest {
    private val context get() = ApplicationProvider.getApplicationContext<Context>()
    private val prefs get() = context.prefs()

    @BeforeTest fun setUp() = clear()
    @AfterTest fun tearDown() = clear()

    private fun clear() {
        AppThemes.rememberApp(null, "own")
        prefs.edit { clear() }
    }

    private fun typeIn(app: String?) = AppThemes.rememberApp(app, "own")
    private fun height(app: String, percent: Int) = prefs.edit { putInt(AppProfile.PREF_HEIGHT_PREFIX + app, percent) }
    private fun pinned(app: String, value: String) = prefs.edit { putString(AppProfile.PREF_PINNED_PREFIX + app, value) }
    private fun folder(app: String, value: String) = prefs.edit { putString(AppProfile.PREF_FOLDER_PREFIX + app, value) }

    // height

    @Test fun `an app without a height has the usual one`() {
        height("mail", 90)
        typeIn("chat")
        assertEquals(1.1f, AppProfile.heightScale(prefs, 1.1f))
        typeIn(null)
        assertEquals(1.1f, AppProfile.heightScale(prefs, 1.1f))
    }

    @Test fun `a height is a share of the usual one`() {
        height("mail", 90)
        typeIn("mail")
        assertEquals(0.9f, AppProfile.heightScale(prefs, 1f), 0.001f)
        assertEquals(0.99f, AppProfile.heightScale(prefs, 1.1f), 0.001f)
    }

    @Test fun `the result stays within what the usual height allows`() {
        height("mail", 130)
        height("chat", 70)
        typeIn("mail")
        assertEquals(1.5f, AppProfile.heightScale(prefs, 1.4f), 0.001f)
        typeIn("chat")
        assertEquals(0.3f, AppProfile.heightScale(prefs, 0.35f), 0.001f)
    }

    @Test fun `a stored height out of range is brought back into it`() {
        height("mail", 900)
        height("chat", 1)
        assertEquals(130, AppProfile.heightPercent(prefs, "mail"))
        assertEquals(70, AppProfile.heightPercent(prefs, "chat"))
    }

    /** The slider works in floats and cuts them off, so 95 can arrive as 94. */
    @Test fun `a height lands on a whole step`() {
        height("mail", 94)
        assertEquals(95, AppProfile.heightPercent(prefs, "mail"))
    }

    @Test fun `one hundred percent is no height of its own`() {
        height("mail", 100)
        assertNull(AppProfile.heightPercent(prefs, "mail"))
        assertTrue(AppProfile.configuredApps(prefs).isEmpty())
    }

    // pinned keys

    @Test fun `an app without its own keys has the usual ones`() {
        addPinnedKey(prefs, ToolbarKey.UNDO)
        pinned("mail", "COPY:true")
        typeIn("chat")
        assertEquals(listOf(ToolbarKey.UNDO), getPinnedToolbarKeys(prefs))
    }

    @Test fun `an app with its own keys has only those`() {
        addPinnedKey(prefs, ToolbarKey.UNDO)
        pinned("mail", "COPY:true|PASTE:true|UNDO:false")
        typeIn("mail")
        assertEquals(listOf(ToolbarKey.COPY, ToolbarKey.PASTE), getPinnedToolbarKeys(prefs))
    }

    @Test fun `an own list may be empty`() {
        addPinnedKey(prefs, ToolbarKey.UNDO)
        pinned("mail", "UNDO:false")
        typeIn("mail")
        assertEquals(emptyList(), getPinnedToolbarKeys(prefs))
        assertTrue(AppProfile.configuredApps(prefs).getValue("mail").ownPinnedKeys)
    }

    @Test fun `pinning in an app with its own keys leaves the usual ones alone`() {
        addPinnedKey(prefs, ToolbarKey.UNDO)
        pinned("mail", "COPY:true|REDO:false")
        typeIn("mail")
        addPinnedKey(prefs, ToolbarKey.REDO)
        removePinnedKey(prefs, ToolbarKey.COPY)
        assertEquals(listOf(ToolbarKey.REDO), getPinnedToolbarKeys(prefs))
        typeIn("chat")
        assertEquals(listOf(ToolbarKey.UNDO), getPinnedToolbarKeys(prefs))
    }

    @Test fun `pinning in an app without its own keys changes the usual ones`() {
        pinned("mail", "COPY:true")
        typeIn("chat")
        addPinnedKey(prefs, ToolbarKey.REDO)
        typeIn(null)
        assertEquals(listOf(ToolbarKey.REDO), getPinnedToolbarKeys(prefs))
        assertFalse("chat" in AppProfile.configuredApps(prefs))
        typeIn("mail")
        assertEquals(listOf(ToolbarKey.COPY), getPinnedToolbarKeys(prefs))
    }

    /** Otherwise a toolbar key added later could never be pinned in that app. */
    @Test fun `an own list learns about new toolbar keys and forgets removed ones`() {
        pinned("mail", "COPY:true|NO_SUCH_KEY:true")
        upgradeToolbarPrefs(prefs)
        val stored = prefs.getString(AppProfile.PREF_PINNED_PREFIX + "mail", "")!!
        assertTrue(stored.startsWith("COPY:true"))
        assertTrue("EDIT_TEXT:false" in stored)
        assertFalse("NO_SUCH_KEY" in stored)
    }

    // folder

    @Test fun `a folder belongs to its app and a blank one is none`() {
        folder("mail", "Práce")
        folder("chat", " ")
        assertEquals("Práce", AppProfile.folder(prefs, "mail"))
        assertNull(AppProfile.folder(prefs, "chat"))
        assertNull(AppProfile.folder(prefs, null))
    }

    // the list

    @Test fun `what was set before profiles existed is in the list`() {
        AppThemes.setThemeFor(context, "a", night = true, themeName = "Ink")
        SuggestionOverride.setForcedApps(context, listOf("b"))
        assertEquals(
            mapOf("a" to AppProfileSummary(theme = true), "b" to AppProfileSummary(forcedSuggestions = true)),
            AppProfile.configuredApps(prefs),
        )
    }

    @Test fun `one app gathers everything it does differently`() {
        AppThemes.setThemeFor(context, "a", night = false, themeName = "Ink")
        SuggestionOverride.setForcedApps(context, listOf("a"))
        height("a", 85); pinned("a", "COPY:true"); folder("a", "Práce")
        assertEquals(
            mapOf("a" to AppProfileSummary(true, 85, true, "Práce", true)),
            AppProfile.configuredApps(prefs),
        )
    }

    /** With remembering on, every app ever typed in has a language. */
    @Test fun `a remembered language alone does not list an app`() {
        prefs.edit { putString(Settings.PREF_SAVED_APP_SUBTYPE_PREFIX + "a", "cs") }
        assertTrue(AppProfile.configuredApps(prefs).isEmpty())
    }

    @Test fun `a package that looks like a key still belongs to itself`() {
        height("com.foo.app_height_x", 80)
        height("com.foo", 90)
        assertEquals(setOf("com.foo.app_height_x", "com.foo"), AppProfile.configuredApps(prefs).keys)
    }

    @Test fun `removing clears everything of one app and nothing of another`() {
        for (app in listOf("a", "a.pro")) {
            AppThemes.setThemeFor(context, app, night = false, themeName = "Ink")
            AppThemes.setThemeFor(context, app, night = true, themeName = "Ink")
            height(app, 85); pinned(app, "COPY:true"); folder(app, "Práce")
            prefs.edit { putString(Settings.PREF_SAVED_APP_SUBTYPE_PREFIX + app, "cs") }
        }
        SuggestionOverride.setForcedApps(context, listOf("a", "a.pro"))
        AppProfile.remove(prefs, "a")
        assertEquals(
            mapOf("a.pro" to AppProfileSummary(true, 85, true, "Práce", true)),
            AppProfile.configuredApps(prefs),
        )
        assertFalse(prefs.contains(Settings.PREF_SAVED_APP_SUBTYPE_PREFIX + "a"))
        assertTrue(prefs.contains(Settings.PREF_SAVED_APP_SUBTYPE_PREFIX + "a.pro"))
        assertTrue(prefs.all.keys.none { it.endsWith("_a") })
    }

    @Test fun `a profile is configuration and goes into a backup`() {
        for (prefix in listOf(AppProfile.PREF_HEIGHT_PREFIX, AppProfile.PREF_PINNED_PREFIX, AppProfile.PREF_FOLDER_PREFIX))
            assertTrue(BackupKeys.isConfiguration(prefix + "com.example"))
    }
}
