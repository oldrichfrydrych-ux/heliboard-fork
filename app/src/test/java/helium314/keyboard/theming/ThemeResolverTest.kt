// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.theming

import android.content.Context
import android.graphics.Typeface
import androidx.core.content.edit
import androidx.test.core.app.ApplicationProvider
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.settings.createPrefKeyForBooleanSettings
import helium314.keyboard.latin.utils.prefs
import helium314.keyboard.theming.perapp.AppThemes
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.assertFalse
import kotlin.test.assertSame

@RunWith(RobolectricTestRunner::class)
class ThemeResolverTest {
    private val context get() = ApplicationProvider.getApplicationContext<Context>()
    private val own = "cz.olda.keyboard.debug"


    /** Robolectric does not reset HeliBoard's SharedPreferences between test methods, so clear
     *  everything these tests write. Same reason as [ThemeStoreTest.clearBundles]. */
    @BeforeTest fun clearThemeState() {
        AppThemes.rememberApp(null, own)
        val prefs = context.prefs()
        prefs.edit {
            prefs.all.keys
                .filter {
                    it.startsWith("theme_bundle_") ||
                        it.startsWith(AppThemes.PREF_DAY_PREFIX) ||
                        it.startsWith(AppThemes.PREF_NIGHT_PREFIX) ||
                        it.startsWith(Settings.PREF_KEY_GAP_SCALE_PREFIX) ||
                        it == Settings.PREF_THEME_COLORS ||
                        it == Settings.PREF_THEME_COLORS_NIGHT ||
                        it == Settings.PREF_THEME_DAY_NIGHT
                }
                .forEach { remove(it) }
        }
    }

    @Test fun builtInWinsWhenNoThemeActive() {
        assertEquals(1.0f, ThemeResolver.keyGapScale(context, 1.0f))
    }

    @Test fun themeBeatsBuiltIn() {
        ThemeStore.put(context, "T", KbTheme(shape = ShapeTokens(keyGapScale = 1.5f)))
        context.prefs().edit { putString(Settings.PREF_THEME_COLORS, "T") }
        assertEquals(1.5f, ThemeResolver.keyGapScale(context, 1.0f))
    }

    @Test fun builtInWinsWhenThemeIsSilentOnThatToken() {
        ThemeStore.put(context, "T", KbTheme(shape = ShapeTokens(keyRadiusDp = 10f)))
        context.prefs().edit { putString(Settings.PREF_THEME_COLORS, "T") }
        assertEquals(1.0f, ThemeResolver.keyGapScale(context, 1.0f))
    }

    // the landscape-tuning anti-goal: an explicit pref must still beat the theme
    @Test fun explicitPreferenceBeatsTheme() {
        ThemeStore.put(context, "T", KbTheme(shape = ShapeTokens(keyGapScale = 1.5f)))
        context.prefs().edit {
            putString(Settings.PREF_THEME_COLORS, "T")
            putFloat(createPrefKeyForBooleanSettings(Settings.PREF_KEY_GAP_SCALE_PREFIX, 0, 2), 1.9f)
        }
        assertEquals(1.9f, Settings.readKeyGapScale(context, context.prefs(), false, false))
    }

    /** The other half of the precedence rule: with no explicit preference, the accessor itself
     *  (not just the resolver) must hand back the theme's value. */
    @Test fun accessorUsesThemeWhenNoExplicitPreference() {
        ThemeStore.put(context, "T", KbTheme(shape = ShapeTokens(keyGapScale = 1.5f)))
        context.prefs().edit { putString(Settings.PREF_THEME_COLORS, "T") }
        assertEquals(1.5f, Settings.readKeyGapScale(context, context.prefs(), false, false))
    }

    // Review Focus 3
    @Test fun slotNamingAMissingBundleFallsBackToBuiltIn() {
        context.prefs().edit { putString(Settings.PREF_THEME_COLORS, "Deleted") }
        assertEquals(1.0f, ThemeResolver.keyGapScale(context, 1.0f))
        assertNull(ThemeResolver.active(context))
    }

    @Test fun daySlotIsUsedWhenNotNight() {
        putBothSlots()
        assertEquals("Day", ThemeResolver.activeThemeName(context))
        assertEquals(1.1f, ThemeResolver.keyGapScale(context, 1.0f))
    }

    @Test
    @Config(qualifiers = "night")
    fun nightSlotIsUsedWhenNight() {
        putBothSlots()
        assertEquals("Night", ThemeResolver.activeThemeName(context))
        assertEquals(1.9f, ThemeResolver.keyGapScale(context, 1.0f))
    }

    /** With day/night switching off, a night device must still resolve to the day slot — that is
     *  what `PREF_THEME_DAY_NIGHT` means today, and Task 3 is what adds "always dark". */
    @Test
    @Config(qualifiers = "night")
    fun nightDeviceUsesDaySlotWhenDayNightIsOff() {
        putBothSlots()
        context.prefs().edit { putBoolean(Settings.PREF_THEME_DAY_NIGHT, false) }
        assertEquals("Day", ThemeResolver.activeThemeName(context))
    }

    @Test fun `a low key has no room for a hint above its letter`() {
        val turned = android.content.res.Configuration(context.resources.configuration)
            .apply { orientation = android.content.res.Configuration.ORIENTATION_LANDSCAPE }
        assertEquals(false, ThemeResolver.hintCentered(context.createConfigurationContext(turned), true))
    }

    // hintCentered is the one token whose fall-through is the fork's own behaviour rather than
    // upstream's, so these pin both directions of that.
    @Test fun hintCenteredFallsThroughToTheForksDefault() {
        assertEquals(true, ThemeResolver.hintCentered(context, true))
    }

    @Test fun themeCanPutTheHintBackInTheCorner() {
        ThemeStore.put(context, "T", KbTheme(typography = TypographyTokens(hintCentered = false)))
        context.prefs().edit { putString(Settings.PREF_THEME_COLORS, "T") }
        assertEquals(false, ThemeResolver.hintCentered(context, true))
    }

    /** A theme that sets other typography but is silent on placement must not be read as "corner":
     *  null and false have to stay distinguishable, same as every other token. */
    @Test fun silenceOnHintPlacementIsNotTheSameAsFalse() {
        ThemeStore.put(context, "T", KbTheme(typography = TypographyTokens(hintScale = 1.2f)))
        context.prefs().edit { putString(Settings.PREF_THEME_COLORS, "T") }
        assertEquals(true, ThemeResolver.hintCentered(context, true))
    }

    // --- labelBold (F10) ------------------------------------------------------------------

    @Test fun labelBoldIsNullWhenNoThemeIsActive() {
        assertNull(ThemeResolver.labelBold(context))
    }

    @Test fun labelBoldReadsTheActiveThemesToken() {
        ThemeStore.put(context, "T", KbTheme(typography = TypographyTokens(labelBold = true)))
        context.prefs().edit { putString(Settings.PREF_THEME_COLORS, "T") }
        assertEquals(true, ThemeResolver.labelBold(context))
    }

    /** null and false stay distinguishable: null means "touch nothing", which is what upstream
     *  does, while false means "put the normal weight back". */
    @Test fun labelBoldReadsATokenSetToFalse() {
        ThemeStore.put(context, "T", KbTheme(typography = TypographyTokens(labelBold = false)))
        context.prefs().edit { putString(Settings.PREF_THEME_COLORS, "T") }
        assertEquals(false, ThemeResolver.labelBold(context))
    }

    @Test fun aNullTokenLeavesTheTypefaceAlone() {
        assertSame(Typeface.MONOSPACE, ThemeResolver.labelTypeface(Typeface.MONOSPACE, null))
    }

    /** Review Focus 4: KeyDrawParams is one long-lived object whose updateParams only overwrites
     *  mTypeface when the key's attributes carry one, so a token that cannot be turned back off
     *  would stick until the keyboard process restarted. */
    @Test fun theTokenTurnedOffReturnsTheNormalWeight() {
        assertEquals(Typeface.NORMAL, ThemeResolver.labelTypeface(Typeface.DEFAULT_BOLD, false).style)
    }

    @Test fun theTokenTurnedOnReturnsTheBoldWeight() {
        assertEquals(Typeface.BOLD, ThemeResolver.labelTypeface(Typeface.DEFAULT, true).style)
    }

    // --- the per-app override (F11) --------------------------------------------------------

    /** The two halves of one app's entry, with a bundle behind each name so a token can tell them
     *  apart. The slots hold a third theme, so nothing passes by accident. */
    private fun putAppAndSlots(packageName: String) {
        ThemeStore.put(context, "App day", KbTheme(shape = ShapeTokens(keyGapScale = 1.2f)))
        ThemeStore.put(context, "App night", KbTheme(shape = ShapeTokens(keyGapScale = 1.8f)))
        AppThemes.setThemeFor(context, packageName, night = false, themeName = "App day")
        AppThemes.setThemeFor(context, packageName, night = true, themeName = "App night")
        putBothSlots()
    }

    @Test fun theCurrentAppsThemeWinsOverTheSlot() {
        putAppAndSlots("cz.x")
        AppThemes.rememberApp("cz.x", own)
        assertEquals("App day", ThemeResolver.activeThemeName(context))
        assertEquals(1.2f, ThemeResolver.keyGapScale(context, 1.0f))
    }

    @Test fun anotherAppsEntryChangesNothing() {
        putAppAndSlots("cz.x")
        AppThemes.rememberApp("org.mozilla.firefox", own)
        assertEquals("Day", ThemeResolver.activeThemeName(context))
        assertEquals(1.1f, ThemeResolver.keyGapScale(context, 1.0f))
    }

    @Test
    @Config(qualifiers = "night")
    fun theNightHalfIsUsedAtNight() {
        putAppAndSlots("cz.x")
        AppThemes.rememberApp("cz.x", own)
        assertEquals("App night", ThemeResolver.activeThemeName(context))
        assertEquals(1.8f, ThemeResolver.keyGapScale(context, 1.0f))
    }

    @Test fun theSlotStandsForTheHalfThatIsUnset() {
        putAppAndSlots("cz.x")
        AppThemes.setThemeFor(context, "cz.x", night = false, themeName = null)
        AppThemes.rememberApp("cz.x", own)
        assertEquals("Day", ThemeResolver.activeThemeName(context))
    }

    /** Review Focus 1: with an app in front but nothing configured for it, the answer must be the
     *  slot's, bit for bit -- otherwise every keyboard open rebuilds the view. */
    @Test fun nothingConfiguredChangesNothing() {
        putBothSlots()
        AppThemes.rememberApp("cz.x", own)
        assertEquals("Day", ThemeResolver.activeThemeName(context))
    }

    @Test fun theGateIsFalseWhenTheNameHasNotMoved() {
        putAppAndSlots("cz.x")
        AppThemes.rememberApp("cz.x", own)
        assertFalse(ThemeResolver.themeChanged(ThemeResolver.activeThemeName(context), context))
    }

    @Test fun theGateIsTrueWhenTheAppBringsAnotherTheme() {
        putAppAndSlots("cz.x")
        AppThemes.rememberApp("cz.x", own)
        assertTrue(ThemeResolver.themeChanged("Day", context))
    }

    /** Review Focus 2: two apps that name the same theme must not cost a rebuild when you move
     *  between them. The gate compares names, which is what makes this true. */
    @Test fun twoAppsNamingTheSameThemeDoNotRebuild() {
        putBothSlots()
        ThemeStore.put(context, "Shared", KbTheme(shape = ShapeTokens(keyGapScale = 1.3f)))
        AppThemes.setThemeFor(context, "cz.x", night = false, themeName = "Shared")
        AppThemes.setThemeFor(context, "cz.y", night = false, themeName = "Shared")
        AppThemes.rememberApp("cz.x", own)
        val builtFor = ThemeResolver.activeThemeName(context)
        AppThemes.rememberApp("cz.y", own)
        assertFalse(ThemeResolver.themeChanged(builtFor, context))
    }

    @Test fun nothingBuiltYetIsAChange() {
        putBothSlots()
        assertTrue(ThemeResolver.themeChanged(null, context))
    }

    /** The gate passes the slot in rather than letting the function re-derive it, so that the check
     *  and the value recorded right after it read one clock. A minute that crosses the schedule
     *  boundary between the two would otherwise record the night half against builtForNight=false. */
    @Test fun theGateAnswersForTheSlotItIsGiven() {
        putBothSlots()
        assertFalse(ThemeResolver.themeChanged("Night", context, night = true))
        assertTrue(ThemeResolver.themeChanged("Night", context, night = false))
        assertEquals("Night", ThemeResolver.activeThemeName(context, night = true))
    }

    private fun putBothSlots() {
        ThemeStore.put(context, "Day", KbTheme(shape = ShapeTokens(keyGapScale = 1.1f)))
        ThemeStore.put(context, "Night", KbTheme(shape = ShapeTokens(keyGapScale = 1.9f)))
        context.prefs().edit {
            putBoolean(Settings.PREF_THEME_DAY_NIGHT, true)
            putString(Settings.PREF_THEME_COLORS, "Day")
            putString(Settings.PREF_THEME_COLORS_NIGHT, "Night")
        }
    }
}
