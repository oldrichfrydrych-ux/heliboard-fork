// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.theming

import android.content.Context
import android.content.res.Configuration
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import helium314.keyboard.latin.settings.Defaults
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.Log
import helium314.keyboard.latin.utils.prefs
import helium314.keyboard.theming.perapp.AppThemes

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
    private const val TAG = "ThemeResolver"

    /** The theme name the keyboard should use now: the current app's own, where it has one, and
     *  otherwise whichever slot the current night state selects. Null if unset.
     *
     *  It deliberately does **not** read `SettingsActivity.forceTheme`. Only
     *  [helium314.keyboard.keyboard.KeyboardTheme.getColorsForCurrentTheme] does, so during a colour
     *  preview the colours belong to the previewed theme while the tokens belong to the resolved
     *  one. That mismatch predates the per-app override and is its own fix; the override does not
     *  widen it: the one place a preview reads this is through `ThemeDrawables`, which already
     *  resolved "whatever is active" rather than the theme being rendered. [AppThemes] clears the
     *  current app for the keyboard's own package, but `SettingsActivity.onCreate` skips
     *  `loadSettings` when values are already loaded, so opening the settings from inside a
     *  configured app does not necessarily clear it; the Compose previews do not go through here,
     *  they are handed their name and bundle explicitly.
     *
     *  Night comes from [ThemeSlots], the same source
     *  [helium314.keyboard.keyboard.KeyboardTheme.getColorsForCurrentTheme] uses, so the bundle and
     *  the colours can never disagree about which slot is live -- and the schedule therefore still
     *  chooses the slot inside an app that has an entry. */
    fun activeThemeName(context: Context, night: Boolean = ThemeSlots.isNight(context)): String? {
        AppThemes.activeOverride(context, night)?.let { return it }
        val prefs = context.prefs()
        return if (night) prefs.getString(Settings.PREF_THEME_COLORS_NIGHT, Defaults.PREF_THEME_COLORS_NIGHT)
        else prefs.getString(Settings.PREF_THEME_COLORS, Defaults.PREF_THEME_COLORS)
    }

    /**
     * Whether the theme a keyboard view was built for is no longer the one that would be resolved
     * now. [builtForTheme] is [activeThemeName]'s answer when the view was built, or null if nothing
     * has been built yet.
     *
     * The comparison is of **names**, not of apps: two apps naming the same theme never cost a
     * rebuild, and that is the whole reason the gate is written this way. Called on the keyboard's
     * build path, beside [ThemeSlots.slotChanged], so it answers false whenever nothing has moved.
     *
     * [night] is passed in by the gate so that the check and the value it records afterwards read
     * one clock, not two: at a minute that crosses the schedule boundary they would otherwise
     * disagree about which slot the view was built for.
     *
     * The log line is deliberate and is what `tools/measure-keyboard-show.sh` counts: over a run of
     * app switches, one line per *theme change*, never one per switch. It is not reached when an
     * earlier term of the gate is already true -- a theme change that coincides with the first open
     * after process start, an orientation change or a pending reload logs nothing -- so the count is
     * a floor, which is what the script's own text says.
     */
    fun themeChanged(builtForTheme: String?, context: Context, night: Boolean = ThemeSlots.isNight(context)): Boolean {
        val live = activeThemeName(context, night)
        if (builtForTheme == live) return false
        Log.i(TAG, "theme changed: $builtForTheme -> $live")
        return true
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
     *  [TypographyTokens.hintCentered]. Never on a phone turned sideways: its keys are too low for
     *  one above the other, and wide enough for a corner. */
    fun hintCentered(context: Context, builtIn: Boolean): Boolean =
        context.resources.configuration.orientation != Configuration.ORIENTATION_LANDSCAPE
            && active(context)?.typography?.hintCentered ?: builtIn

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
