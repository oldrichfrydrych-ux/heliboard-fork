// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.theming

import android.content.Context
import androidx.core.content.edit
import androidx.test.core.app.ApplicationProvider
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.prefs
import helium314.keyboard.settings.SettingsActivity
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
class ThemeSlotsTest {
    private val context get() = ApplicationProvider.getApplicationContext<Context>()

    /** Robolectric does not reset HeliBoard's SharedPreferences between test methods. */
    @BeforeTest fun clearModeState() {
        val prefs = context.prefs()
        prefs.edit {
            prefs.all.keys
                .filter { it.startsWith("theme_mode") || it.startsWith("theme_schedule_") || it == Settings.PREF_THEME_DAY_NIGHT }
                .forEach { remove(it) }
        }
    }

    @Test fun defaultModeIsFollowSystem() {
        assertEquals(ThemeSlots.Mode.FOLLOW_SYSTEM, ThemeSlots.mode(context))
    }

    @Test fun defaultScheduleIsTenPmToSixAm() {
        assertEquals(22 * 60 to 6 * 60, ThemeSlots.schedule(context))
    }

    @Test fun modeRoundTrips() {
        ThemeSlots.setMode(context, ThemeSlots.Mode.SCHEDULE)
        assertEquals(ThemeSlots.Mode.SCHEDULE, ThemeSlots.mode(context))
    }

    @Test fun alwaysLightIsNeverNight() {
        ThemeSlots.setMode(context, ThemeSlots.Mode.ALWAYS_LIGHT)
        assertFalse(ThemeSlots.isNight(context))
    }

    @Test
    @Config(qualifiers = "night")
    fun alwaysLightIsNotNightEvenOnANightDevice() {
        ThemeSlots.setMode(context, ThemeSlots.Mode.ALWAYS_LIGHT)
        context.prefs().edit { putBoolean(Settings.PREF_THEME_DAY_NIGHT, true) }
        assertFalse(ThemeSlots.isNight(context))
    }

    @Test fun alwaysDarkIsAlwaysNight() {
        ThemeSlots.setMode(context, ThemeSlots.Mode.ALWAYS_DARK)
        assertTrue(ThemeSlots.isNight(context))
    }

    /** The gap this whole task exists to close: with only `PREF_THEME_DAY_NIGHT`, a day device
     *  could never show the dark slot. */
    @Test fun alwaysDarkIsNightOnADayDevice() {
        ThemeSlots.setMode(context, ThemeSlots.Mode.ALWAYS_DARK)
        context.prefs().edit { putBoolean(Settings.PREF_THEME_DAY_NIGHT, true) }
        assertTrue(ThemeSlots.isNight(context))
    }

    // FOLLOW_SYSTEM must keep today's behaviour exactly: isNight(res) && PREF_THEME_DAY_NIGHT
    @Test
    @Config(qualifiers = "night")
    fun followSystemIsNightOnANightDevice() {
        context.prefs().edit { putBoolean(Settings.PREF_THEME_DAY_NIGHT, true) }
        assertTrue(ThemeSlots.isNight(context))
    }

    @Test
    @Config(qualifiers = "night")
    fun followSystemIgnoresANightDeviceWhenDayNightIsOff() {
        context.prefs().edit { putBoolean(Settings.PREF_THEME_DAY_NIGHT, false) }
        assertFalse(ThemeSlots.isNight(context))
    }

    @Test fun followSystemIsNotNightOnADayDevice() {
        context.prefs().edit { putBoolean(Settings.PREF_THEME_DAY_NIGHT, true) }
        assertFalse(ThemeSlots.isNight(context))
    }

    @Test fun scheduleInsideWindowIsNight() {
        ThemeSlots.setMode(context, ThemeSlots.Mode.SCHEDULE)
        ThemeSlots.setSchedule(context, 22 * 60, 6 * 60)
        assertTrue(ThemeSlots.isNight(context, 23 * 60 + 30))
    }

    // Review Focus 4
    @Test fun scheduleWrapsPastMidnight() {
        ThemeSlots.setMode(context, ThemeSlots.Mode.SCHEDULE)
        ThemeSlots.setSchedule(context, 22 * 60, 6 * 60)
        assertTrue(ThemeSlots.isNight(context, 2 * 60))
        assertFalse(ThemeSlots.isNight(context, 12 * 60))
        assertFalse(ThemeSlots.isNight(context, 21 * 60 + 59))
    }

    @Test fun scheduleBoundariesAreInclusiveAtFromExclusiveAtTo() {
        ThemeSlots.setMode(context, ThemeSlots.Mode.SCHEDULE)
        ThemeSlots.setSchedule(context, 22 * 60, 6 * 60)
        assertTrue(ThemeSlots.isNight(context, 22 * 60))
        assertFalse(ThemeSlots.isNight(context, 6 * 60))
    }

    @Test fun daytimeWindowDoesNotWrap() {
        ThemeSlots.setMode(context, ThemeSlots.Mode.SCHEDULE)
        ThemeSlots.setSchedule(context, 9 * 60, 17 * 60)
        assertTrue(ThemeSlots.isNight(context, 12 * 60))
        assertFalse(ThemeSlots.isNight(context, 20 * 60))
    }

    /** A schedule whose ends are equal selects nothing rather than everything — otherwise a
     *  mis-set window would silently pin the keyboard to one slot forever. */
    @Test fun anEmptyWindowIsNeverNight() {
        ThemeSlots.setMode(context, ThemeSlots.Mode.SCHEDULE)
        ThemeSlots.setSchedule(context, 8 * 60, 8 * 60)
        assertFalse(ThemeSlots.isNight(context, 8 * 60))
        assertFalse(ThemeSlots.isNight(context, 20 * 60))
    }

    /** The settings screen's live-preview flag must win over the mode, or the preview shows one
     *  slot's colours against the other slot's shape and background. */
    @Test fun theSettingsPreviewFlagWinsOverTheMode() {
        ThemeSlots.setMode(context, ThemeSlots.Mode.ALWAYS_LIGHT)
        SettingsActivity.forceNight = true
        try {
            assertTrue(ThemeSlots.isNight(context))
        } finally {
            SettingsActivity.forceNight = null
        }
    }

    @Test fun theSettingsPreviewFlagCanForceLightToo() {
        ThemeSlots.setMode(context, ThemeSlots.Mode.ALWAYS_DARK)
        SettingsActivity.forceNight = false
        try {
            assertFalse(ThemeSlots.isNight(context))
        } finally {
            SettingsActivity.forceNight = null
        }
    }

    @Test fun currentMinuteOfDayIsWithinADay() {
        val now = ThemeSlots.currentMinuteOfDay()
        assertTrue(now in 0..1439, "minute of day out of range: $now")
    }
}
