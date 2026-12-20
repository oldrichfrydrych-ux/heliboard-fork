// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.theming

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import helium314.keyboard.latin.settings.Defaults
import helium314.keyboard.latin.settings.Settings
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
     *  Night comes from [ThemeSlots], the same source
     *  [helium314.keyboard.keyboard.KeyboardTheme.getColorsForCurrentTheme] now uses, so the
     *  bundle and the colours can never disagree about which slot is live. */
    fun activeThemeName(context: Context, night: Boolean = ThemeSlots.isNight(context)): String? {
        val prefs = context.prefs()
        return if (night) prefs.getString(Settings.PREF_THEME_COLORS_NIGHT, Defaults.PREF_THEME_COLORS_NIGHT)
        else prefs.getString(Settings.PREF_THEME_COLORS, Defaults.PREF_THEME_COLORS)
    }

    /** The active theme's bundle, or null when the active slot names a theme with no bundle —
     *  which includes every one of upstream's built-in colour themes, and a slot still naming a
     *  theme whose bundle was deleted. Callers fall back to their built-in default. */
    fun active(context: Context, night: Boolean = ThemeSlots.isNight(context)): KbTheme? =
        activeThemeName(context, night)?.let { ThemeStore.get(context, it) }

    /**
     * The theme's keyboard background for the [night] slot, or null when it sets none.
     *
     * [night] is passed in rather than re-derived because the caller may be rendering a slot that
     * [ThemeSlots] would not choose: `getThemeColors` can be driven by
     * `SettingsActivity.forceNight`, the settings preview flag. Re-deriving would show the
     * preview's colours against the other slot's background.
     *
     * A gradient needs both ends and wins over a solid, being the more specific choice.
     */
    fun backgroundDrawable(context: Context, night: Boolean): Drawable? {
        val background = active(context, night)?.background ?: return null
        val from = background.gradientFrom
        val to = background.gradientTo
        if (from != null && to != null) {
            return GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(from, to))
        }
        return background.solid?.let { ColorDrawable(it) }
    }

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

    /** Whether the more-keys hint is centred above the key label instead of being tucked into the
     *  key's top-right corner. Unlike every other accessor here, the [builtIn] its callers pass
     *  is the *fork's* default (`true`), not upstream's behaviour — see
     *  [TypographyTokens.hintCentered]. */
    fun hintCentered(context: Context, builtIn: Boolean): Boolean =
        active(context)?.typography?.hintCentered ?: builtIn

    /** Whether key labels are drawn in the bold weight. Nullable, unlike [labelScale]: null means
     *  the theme does not set it and the caller leaves the typeface exactly as it found it, which
     *  is upstream's behaviour. There is no [labelScale]-style `builtIn` because the built-in
     *  behaviour is "whatever the key's own visual attributes said", which is not a Boolean. */
    fun labelBold(context: Context): Boolean? = active(context)?.typography?.labelBold

    /** [current] in the weight [bold] asks for, deriving from whatever typeface is in place rather
     *  than replacing it, so a theme that sets a bold label does not also throw away a custom font.
     *  A null [bold] hands [current] back untouched; false puts the normal weight back, because
     *  `KeyDrawParams` is one long-lived object and a weight it cannot unset would stick until the
     *  keyboard process restarted. Pure, so both directions are unit-testable. */
    fun labelTypeface(current: Typeface, bold: Boolean?): Typeface =
        if (bold == null) current
        else Typeface.create(current, if (bold) Typeface.BOLD else Typeface.NORMAL)

    /** The active theme's motion tokens, or null when no theme is active — which includes every
     *  one of upstream's built-in colour themes. Unlike the other accessors this one hands back
     *  the tokens rather than a resolved value, because resolving them needs the whole of
     *  [helium314.keyboard.theming.motion.MotionSpec]: a profile name, a clamp, and the system's
     *  animation setting. */
    fun motion(context: Context): MotionTokens? = active(context)?.motion
}
