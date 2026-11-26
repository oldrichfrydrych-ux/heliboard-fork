// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.theming

import android.content.Context
import helium314.keyboard.latin.settings.Defaults
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.ResourceUtils
import helium314.keyboard.latin.utils.prefs

/**
 * The one question upstream code asks this module: is a theme active, and what does it say for
 * this token?
 *
 * Each accessor takes the **built-in default** and hands it straight back when the theme is
 * silent. That is what lets the hooks in `Settings.java` replace only the default argument of an
 * existing preference lookup:
 *
 * ```
 * prefs.getFloat(keyForThisOrientation, ThemeResolver.INSTANCE.keyGapScale(context, defaultValue))
 * ```
 *
 * so the precedence is **explicit preference > active theme > built-in default**. A value the
 * user set by hand for one orientation is never read from the theme and never overwritten by it,
 * which is the whole reason a hand-tuned landscape key gap survives switching themes.
 *
 * Every accessor takes a [Context] explicitly rather than reading a cached application instance:
 * `App.onCreate` runs its initialisers in parallel coroutines, so anything depending on a global
 * being set first would be racy, and all eight call sites already have a `Context` in scope.
 */
object ThemeResolver {
    /** The theme name in whichever slot the current night state selects, or null if unset.
     *
     *  The night test is deliberately the same expression
     *  [helium314.keyboard.keyboard.KeyboardTheme.getColorsForCurrentTheme] uses, so the bundle
     *  and the colours can never disagree about which slot is live. Task 3 moves both onto the
     *  four-way mode. */
    fun activeThemeName(context: Context): String? {
        val prefs = context.prefs()
        val isNight = ResourceUtils.isNight(context.resources) &&
            prefs.getBoolean(Settings.PREF_THEME_DAY_NIGHT, Defaults.PREF_THEME_DAY_NIGHT)
        return if (isNight) prefs.getString(Settings.PREF_THEME_COLORS_NIGHT, Defaults.PREF_THEME_COLORS_NIGHT)
        else prefs.getString(Settings.PREF_THEME_COLORS, Defaults.PREF_THEME_COLORS)
    }

    /** The active theme's bundle, or null when the active slot names a theme with no bundle —
     *  which includes every one of upstream's built-in colour themes, and a slot still naming a
     *  theme whose bundle was deleted. Callers fall back to their built-in default. */
    fun active(context: Context): KbTheme? =
        activeThemeName(context)?.let { ThemeStore.get(context, it) }

    fun keyGapScale(context: Context, builtIn: Float): Float =
        active(context)?.shape?.keyGapScale ?: builtIn

    fun keyboardHeightScale(context: Context, builtIn: Float): Float =
        active(context)?.shape?.keyboardHeightScale ?: builtIn

    fun bottomRowScale(context: Context, builtIn: Float): Float =
        active(context)?.shape?.bottomRowScale ?: builtIn

    fun bottomPaddingScale(context: Context, builtIn: Float): Float =
        active(context)?.shape?.bottomPaddingScale ?: builtIn

    fun sidePaddingScale(context: Context, builtIn: Float): Float =
        active(context)?.shape?.sidePaddingScale ?: builtIn

    // No splitSpacerScale: the spec's Shape group does not include the split spacer, and
    // ShapeTokens has no field for it. See the Task 2 ruling in the ledger.

    fun labelScale(context: Context, builtIn: Float): Float =
        active(context)?.typography?.labelScale ?: builtIn

    fun hintScale(context: Context, builtIn: Float): Float =
        active(context)?.typography?.hintScale ?: builtIn
}
