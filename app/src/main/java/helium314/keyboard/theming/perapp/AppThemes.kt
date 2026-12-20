// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.theming.perapp

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import helium314.keyboard.latin.utils.prefs

/**
 * Which apps get a theme of their own, and which app is being typed into.
 *
 * An entry is a **pair**: a day theme and a night theme, either of which may be unset. The slot is
 * still chosen by [helium314.keyboard.theming.ThemeSlots], so the schedule and the four-way mode
 * apply inside a configured app exactly as outside it -- the override only changes which theme each
 * slot names there.
 *
 * **Why the slot is in the key's prefix and not a suffix.** An underscore is legal in a package
 * name, so `theme_app_<package>_night` is ambiguous: `theme_app_com.foo.my_night` would be both the
 * night key of `com.foo.my` and the day key of `com.foo.my_night`, and the prefix scan in
 * [configuredApps] could not tell them apart. Two distinct prefixes cannot collide.
 *
 * **Why two keys per app rather than one packed preference.** Theme names are user-chosen and may
 * hold a comma or an `=`, so a packed string -- the shape
 * [helium314.keyboard.suggestionoverride.SuggestionOverride] uses for its package list -- would need
 * escaping. One key per app and slot needs none, and the configured list is then a prefix scan, the
 * same way theme names themselves are listed in `KeyboardTheme.getExistingThemeNames`.
 */
object AppThemes {
    const val PREF_DAY_PREFIX = "theme_app_day_"
    const val PREF_NIGHT_PREFIX = "theme_app_night_"

    private fun keyFor(packageName: String, night: Boolean) =
        (if (night) PREF_NIGHT_PREFIX else PREF_DAY_PREFIX) + packageName

    /**
     * The theme [packageName] names for the [night] slot, or null when it names none.
     *
     * Takes [SharedPreferences] rather than a [Context] so the JVM test needs no Android, the same
     * trade [helium314.keyboard.suggestionoverride.SuggestionOverride.isForced] and
     * [helium314.keyboard.autocaps.AutoCapsOverride.widen] make. A null package is the
     * no-editor-info case and a blank one is what a half-written entry would leave; neither may
     * match anything, and a blank *value* reads as unset, so clearing half a pair is the same as
     * never having set it.
     */
    fun themeFor(prefs: SharedPreferences, packageName: String?, night: Boolean): String? {
        if (packageName.isNullOrBlank()) return null
        return prefs.getString(keyFor(packageName, night), null)?.takeIf { it.isNotBlank() }
    }

    /** Both halves of [packageName]'s entry, day first. */
    fun pairFor(prefs: SharedPreferences, packageName: String?): Pair<String?, String?> =
        themeFor(prefs, packageName, night = false) to themeFor(prefs, packageName, night = true)

    /**
     * Every app with an entry, mapped to its pair, for the settings list.
     *
     * Reads `prefs.all`, which copies the whole preference map, so it is for the settings only and
     * never for the keyboard's build path.
     */
    fun configuredApps(prefs: SharedPreferences): Map<String, Pair<String?, String?>> {
        val packages = prefs.all.keys.mapNotNullTo(sortedSetOf()) {
            when {
                it.startsWith(PREF_DAY_PREFIX) -> it.removePrefix(PREF_DAY_PREFIX)
                it.startsWith(PREF_NIGHT_PREFIX) -> it.removePrefix(PREF_NIGHT_PREFIX)
                else -> null
            }
        }
        return packages.associateWith { pairFor(prefs, it) }
            .filterValues { it.first != null || it.second != null }
    }

    /** Sets or, with a null or blank [themeName], removes one half of [packageName]'s entry. */
    fun setThemeFor(context: Context, packageName: String, night: Boolean, themeName: String?) {
        context.prefs().edit {
            if (themeName.isNullOrBlank()) remove(keyFor(packageName, night))
            else putString(keyFor(packageName, night), themeName)
        }
    }

    /**
     * Points every entry naming [from] at [to].
     *
     * `KeyboardTheme.renameUserColors` rewrites both global slots and moves the token bundle, so
     * without this the per-app keys would be the only holders left pointing at a name that no
     * longer exists -- and the settings dialog, which drops a half whose theme is gone, would then
     * delete them. Scans `prefs.all`; called from the settings, never from the build path.
     */
    fun renameTheme(prefs: SharedPreferences, from: String, to: String) {
        val stale = prefs.all.filter { (key, value) ->
            (key.startsWith(PREF_DAY_PREFIX) || key.startsWith(PREF_NIGHT_PREFIX)) && value == from
        }
        if (stale.isEmpty()) return
        prefs.edit { stale.keys.forEach { putString(it, to) } }
    }

    /**
     * The app being typed into, or null.
     *
     * A field, not a preference, for the reason
     * [helium314.keyboard.suggestionoverride.SuggestionOverride.rememberApp] records:
     * `Settings.reloadOnChanged` is true for any key off its short list, so storing this would
     * reload every setting on every focus change -- and the write would happen inside the
     * `SettingsValues` constructor that the reload path itself calls while holding
     * `mSettingsValuesLock`. The settings UI and the IME share one process, so a field reaches both.
     */
    @Volatile
    var current: String? = null
        private set

    /**
     * Records [packageName] as the app being typed into.
     *
     * Differs from [helium314.keyboard.suggestionoverride.SuggestionOverride.rememberApp] in one way
     * that matters: the keyboard's own package, and no package at all, **clear** `current` instead
     * of leaving the previous value standing. A stale value there only means the picker offers the
     * wrong app; here it would mean the keyboard drawn over the app's own settings keeps the theme
     * of whatever app was typed in last. The picker's "app last typed in" therefore comes from
     * `SuggestionOverride.lastApp`, which already holds exactly that.
     */
    @JvmStatic
    fun rememberApp(packageName: String?, ownPackageName: String) {
        current = if (packageName.isNullOrBlank() || packageName == ownPackageName) null else packageName
    }

    /**
     * The theme the current app names for the [night] slot, or null -- the one question the theme
     * lookup asks. With no current app it answers without reading a preference at all, which is
     * what makes a phone with nothing configured pay nothing.
     */
    fun activeOverride(context: Context, night: Boolean): String? {
        val packageName = current ?: return null
        return themeFor(context.prefs(), packageName, night)
    }
}
