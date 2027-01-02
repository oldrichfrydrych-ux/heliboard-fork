// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.theming

import kotlinx.serialization.Serializable

/**
 * The design tokens a theme owns, grouped by kind.
 *
 * Colour is deliberately absent: HeliBoard already stores a named colour theme per name (see
 * [helium314.keyboard.keyboard.KeyboardTheme.readUserColors]) and already assigns one to the day
 * slot and one to the night slot. A [KbTheme] attaches the groups upstream has no home for to
 * that same theme name, so there is one named theme and one colour store, not two.
 *
 * **Every token is nullable and defaults to null, and null means "this theme does not set it".**
 * That is what the precedence rule keys on: a token the theme leaves null falls through to the
 * built-in default, while an explicitly set preference always wins over both. Keeping the
 * distinction between "unset" and "set to the default value" is the only reason a hand-tuned
 * landscape key gap survives a theme switch.
 *
 * [ShapeTokens.roundedStyle] is the one exception: true draws the theme in the Rounded style with key
 * borders even where the settings say otherwise, because without them its keys have no shape to
 * round. The settings are not written, so they hold again for the next theme. See [RoundedStyle].
 */
@Serializable
data class ShapeTokens(
    val keyRadiusDp: Float? = null,
    val keyGapScale: Float? = null,
    val keyboardHeightScale: Float? = null,
    val bottomRowScale: Float? = null,
    val bottomPaddingScale: Float? = null,
    val sidePaddingScale: Float? = null,
    val roundedStyle: Boolean? = null,
)

/** [labelBold] derives the bold weight of whatever typeface the key label would otherwise be drawn
 *  in, rather than replacing it, so a custom font survives it. It is applied *after*
 *  `KeyboardTypeface.resolve`, because a custom font replaces `KeyDrawParams.mTypeface` outright
 *  and a weight written before the resolve would be discarded.
 *
 *  Null means the theme does not set it and the typeface is left exactly as upstream leaves it;
 *  false forces the normal weight, which matters because `KeyDrawParams` outlives one keyboard.
 *  The switch in the theme editor writes null rather than false when turned off: false would
 *  override a style whose own `keyTypeface` is bold (Holo's is) with no way back from that screen,
 *  so an explicit false only ever arrives from an imported `.kbtheme`. See
 *  [ThemeResolver.labelTypeface], `KeyboardView.setKeyboard` and `KeyboardView.onDrawKeyTopVisuals`.
 *
 *  [hintCentered] is the one token whose fall-through is **not** upstream's behaviour. Upstream
 *  draws the more-keys hint -- the accented letter shown above a key -- in the key's top-right
 *  corner; the design this fork follows centres it above the label, and that reads as the right
 *  placement rather than as a matter of taste, so the fork's default is centred and a theme sets
 *  `false` to get the corner back. See `KeyboardView.onDrawKeyTopVisuals`. */
@Serializable
data class TypographyTokens(
    val labelScale: Float? = null,
    val labelBold: Boolean? = null,
    val hintScale: Float? = null,
    val hintCentered: Boolean? = null,
)

/** A solid colour, or a two-stop gradient. No image: background images stay global, keyed by
 *  night and orientation, in [helium314.keyboard.latin.settings.Settings.getCustomBackgroundFile]. */
@Serializable
data class BackgroundTokens(
    val solid: Int? = null,
    val gradientFrom: Int? = null,
    val gradientTo: Int? = null,
)

/** How much the keyboard moves. Read through [ThemeResolver.motion] and resolved by
 *  [helium314.keyboard.theming.motion.MotionSpec], which also applies the system's own animation
 *  setting. Set in the theme editor. */
@Serializable
data class MotionTokens(
    val profile: String? = null,
    val durationMultiplier: Float? = null,
)

/** What a key does under the finger beyond shrinking.
 *
 *  [pressedRadiusDp] is the corner radius of a fully pressed key. Null means the shape does not
 *  change. It only takes effect beside [ShapeTokens.keyRadiusDp]: without it the resting radius
 *  lives in upstream's XML and is not known here. See
 *  [helium314.keyboard.theming.motion.KeyShape].
 *
 *  [lightStrength], from 0 to 1, is how strong the light under the finger is where it is strongest.
 *  Null means there is none. A strength that would make the letter unreadable is lowered when it is
 *  drawn. See [helium314.keyboard.theming.motion.TouchLight]. */
@Serializable
data class FeedbackTokens(
    val pressedRadiusDp: Float? = null,
    val lightStrength: Float? = null,
)

@Serializable
data class KbTheme(
    val shape: ShapeTokens = ShapeTokens(),
    val typography: TypographyTokens = TypographyTokens(),
    val background: BackgroundTokens = BackgroundTokens(),
    val motion: MotionTokens = MotionTokens(),
    val feedback: FeedbackTokens = FeedbackTokens(),
)
