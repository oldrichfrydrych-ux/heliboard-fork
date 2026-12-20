// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.theming

import android.content.Context
import androidx.core.content.edit
import helium314.keyboard.latin.settings.Defaults
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.ResourceUtils
import helium314.keyboard.latin.utils.prefs
import helium314.keyboard.settings.SettingsActivity
import java.util.Calendar

/**
 * Decides which of the two theme slots is live.
 *
 * The slots themselves are upstream's: `PREF_THEME_COLORS` for day and `PREF_THEME_COLORS_NIGHT`
 * for night. This only answers *which one*, so a theme assigned in the existing Appearance screen
 * is the theme that applies — one assignment, not two.
 *
 * Upstream can express only two of the four modes the spec asks for: `PREF_THEME_DAY_NIGHT` is a
 * single boolean, and with it off `isNight` is always false, so the dark slot is unreachable on a
 * day device. [Mode.ALWAYS_DARK] and [Mode.SCHEDULE] are what this adds; [Mode.FOLLOW_SYSTEM]
 * reproduces today's behaviour exactly, so an existing install sees no change.
 */
object ThemeSlots {
    enum class Mode { FOLLOW_SYSTEM, ALWAYS_LIGHT, ALWAYS_DARK, SCHEDULE }

    private const val KEY_MODE = "theme_mode"
    private const val KEY_SCHEDULE_FROM = "theme_schedule_from"
    private const val KEY_SCHEDULE_TO = "theme_schedule_to"

    private const val DEFAULT_FROM = 22 * 60 // 22:00
    private const val DEFAULT_TO = 6 * 60 // 06:00

    private const val MINUTES_PER_DAY = 24 * 60

    fun mode(context: Context): Mode {
        val raw = context.prefs().getString(KEY_MODE, null) ?: return Mode.FOLLOW_SYSTEM
        return runCatching { Mode.valueOf(raw) }.getOrDefault(Mode.FOLLOW_SYSTEM)
    }

    fun setMode(context: Context, mode: Mode) {
        context.prefs().edit { putString(KEY_MODE, mode.name) }
    }

    /** The night window as (from, to) in minutes since midnight. */
    fun schedule(context: Context): Pair<Int, Int> {
        val prefs = context.prefs()
        return prefs.getInt(KEY_SCHEDULE_FROM, DEFAULT_FROM) to prefs.getInt(KEY_SCHEDULE_TO, DEFAULT_TO)
    }

    fun setSchedule(context: Context, fromMinutes: Int, toMinutes: Int) {
        context.prefs().edit {
            putInt(KEY_SCHEDULE_FROM, fromMinutes)
            putInt(KEY_SCHEDULE_TO, toMinutes)
        }
    }

    /** Whether the night slot is live. [nowMinutes] is injectable so the schedule can be tested
     *  without waiting for a particular time of day. */
    fun isNight(context: Context, nowMinutes: Int = currentMinuteOfDay()): Boolean =
        // The settings screen's live-preview flag wins over the mode. Checked here rather than
        // only at KeyboardTheme.getColorsForCurrentTheme so that every token resolved through
        // ThemeResolver honours it too -- otherwise a preview shows one slot's colours against
        // the other slot's gap, height, padding and font scale.
        SettingsActivity.forceNight ?: when (mode(context)) {
            Mode.ALWAYS_LIGHT -> false
            Mode.ALWAYS_DARK -> true
            Mode.SCHEDULE -> {
                val (from, to) = schedule(context)
                // from > to means the window crosses midnight (22:00–06:00), so it is the union
                // of two spans rather than one range. Equal ends select nothing, not everything:
                // a mis-set window should not pin the keyboard to one slot forever.
                if (from > to) nowMinutes >= from || nowMinutes < to
                else nowMinutes >= from && nowMinutes < to
            }
            // exactly what KeyboardTheme.getColorsForCurrentTheme did before this task
            Mode.FOLLOW_SYSTEM -> ResourceUtils.isNight(context.resources) &&
                context.prefs().getBoolean(Settings.PREF_THEME_DAY_NIGHT, Defaults.PREF_THEME_DAY_NIGHT)
        }

    /** Whether the slot a keyboard view was built for is no longer the live one.
     *  [builtForNight] is what [isNight] answered when the view was built, or `null` if nothing has
     *  been built yet. Called on the keyboard's build path, so it answers `false` whenever nothing
     *  has moved -- a `true` for an unchanged slot would rebuild the view on every keyboard open. */
    fun slotChanged(builtForNight: Boolean?, context: Context, nowMinutes: Int = currentMinuteOfDay()): Boolean =
        builtForNight != isNight(context, nowMinutes)

    /** Minutes since local midnight. Uses [Calendar] rather than `java.time`: core library
     *  desugaring is off in this project, so `java.time` is unavailable at `minSdk 24` — the same
     *  reason upstream's `Log.kt` API-gates `LocalDateTime`. */
    fun currentMinuteOfDay(): Int {
        val now = Calendar.getInstance()
        return (now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE)) % MINUTES_PER_DAY
    }
}
