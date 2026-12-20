// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.theming

import android.content.Context
import android.graphics.Typeface
import androidx.core.content.edit
import androidx.test.core.app.ApplicationProvider
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.settings.createPrefKeyForBooleanSettings
import helium314.keyboard.latin.utils.prefs
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame

@RunWith(RobolectricTestRunner::class)
class ThemeResolverTest {
    private val context get() = ApplicationProvider.getApplicationContext<Context>()

    /** Robolectric does not reset HeliBoard's SharedPreferences between test methods, so clear
     *  everything these tests write. Same reason as [ThemeStoreTest.clearBundles]. */
    @BeforeTest fun clearThemeState() {
        val prefs = context.prefs()
        prefs.edit {
            prefs.all.keys
                .filter {
                    it.startsWith("theme_bundle_") ||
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
