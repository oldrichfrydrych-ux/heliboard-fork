// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.theming.motion

import android.content.Context
import android.provider.Settings
import helium314.keyboard.keyboard.KeyboardElement
import helium314.keyboard.theming.ThemeResolver
import kotlin.math.min
import kotlin.math.roundToLong

/**
 * Which of Material 3's two motion schemes a theme asks for, or none at all.
 *
 * [NONE] is the prototype's "Stock HeliBoard" mode: not a scheme with everything set to zero, but
 * no animation created at all.
 */
enum class MotionProfile { EXPRESSIVE, STANDARD, NONE }

/**
 * Which spring a surface asks for.
 *
 * Material 3's own split: **spatial** springs move or resize something and are allowed to
 * overshoot; **effects** springs carry colour and opacity and never do, their damping ratio being
 * exactly 1. Only the spatial springs differ between the two schemes — that is what makes
 * Expressive expressive.
 *
 * [PRESS_DOWN] is the fork's own seventh role, not one of M3's six. It is a spatial change driven
 * by critically damped numbers, because a key being held must not wobble, and it is the one role
 * the speed multiplier never touches.
 */
enum class SpringRole {
    SPATIAL_FAST, SPATIAL_DEFAULT, SPATIAL_SLOW,
    EFFECTS_FAST, EFFECTS_DEFAULT, EFFECTS_SLOW,
    PRESS_DOWN,
}

/** A spring, as both `androidx.dynamicanimation` and Compose describe one. */
data class SpringSpec(val dampingRatio: Float, val stiffness: Float)

/**
 * A theme's motion, resolved: the scheme, the speed, and whether to animate at all.
 *
 * Read once per keyboard build and held, not consulted per key per frame.
 */
data class Motion(val profile: MotionProfile, val multiplier: Float, val enabled: Boolean) {
    /** The spring for [role] under this profile, slowed by this [multiplier]. */
    fun spec(role: SpringRole): SpringSpec = MotionSpec.spec(profile, role, multiplier)

    /** The delay before the [index]th sibling in a staggered group starts. */
    fun staggerMs(index: Int): Long = MotionSpec.staggerMs(index, multiplier)

    /**
     * The delay for the [index]th suggestion chip, which is capped.
     *
     * A chip is transparent until its delay elapses, and the strip is rebuilt on every keystroke.
     * Scaled by a 3x multiplier the third chip would wait 270 ms — longer than the gap between
     * keystrokes — so it would never be seen at all. The cap keeps the stagger visible at normal
     * speeds without letting a suggestion disappear at slow ones.
     */
    fun chipStaggerMs(index: Int): Long =
        min(staggerMs(index), MotionSpec.CHIP_STAGGER_CAP_MS)
}

/**
 * The motion token layer: it turns a theme's two knobs into spring specs.
 *
 * Material 3 Expressive defines motion by a damping ratio and a stiffness rather than by a
 * duration and an easing curve, so there is nothing here in milliseconds except the stagger
 * delays, which really are delays.
 */
object MotionSpec {
    /** The lowest and highest the theme's `durationMultiplier` may be, matching the prototype's
     *  own prop range. */
    const val MIN_MULTIPLIER = 0.5f
    const val MAX_MULTIPLIER = 3.0f

    /** The gap between one staggered sibling and the next, from the prototype's
     *  `animation-delay: calc(45ms * var(--spd))`. A delay, not a duration, so it scales
     *  linearly with the multiplier rather than by its square. */
    const val STAGGER_MS = 45L

    /** Past this many siblings the delay stops growing, so a long suggestion strip does not take
     *  visibly longer to arrive than a short one. The prototype stops at four children too. */
    const val MAX_STAGGER_INDEX = 3

    /** How far a key shrinks while held, from the prototype's `.key.down { transform: scale(.88) }`. */
    const val KEY_PRESS_SCALE = 0.88f

    /** The longest a suggestion chip may be made to wait before it appears. See
     *  [Motion.chipStaggerMs]. */
    const val CHIP_STAGGER_CAP_MS = 90L

    // The two schemes, from androidx.compose.material3's generated tokens (v0_14_0):
    // tokens/ExpressiveMotionTokens.kt and tokens/StandardMotionTokens.kt. Taken from the library
    // source rather than from documentation or community ports, which contradict each other.
    private val EXPRESSIVE = mapOf(
        SpringRole.SPATIAL_FAST to SpringSpec(0.6f, 800f),
        SpringRole.SPATIAL_DEFAULT to SpringSpec(0.8f, 380f),
        SpringRole.SPATIAL_SLOW to SpringSpec(0.8f, 200f),
        SpringRole.EFFECTS_FAST to SpringSpec(1.0f, 3800f),
        SpringRole.EFFECTS_DEFAULT to SpringSpec(1.0f, 1600f),
        SpringRole.EFFECTS_SLOW to SpringSpec(1.0f, 800f),
    )
    private val STANDARD = mapOf(
        SpringRole.SPATIAL_FAST to SpringSpec(0.9f, 1400f),
        SpringRole.SPATIAL_DEFAULT to SpringSpec(0.9f, 700f),
        SpringRole.SPATIAL_SLOW to SpringSpec(0.9f, 300f),
        SpringRole.EFFECTS_FAST to SpringSpec(1.0f, 3800f),
        SpringRole.EFFECTS_DEFAULT to SpringSpec(1.0f, 1600f),
        SpringRole.EFFECTS_SLOW to SpringSpec(1.0f, 800f),
    )

    /** The press-down spring: critically damped, and never slowed. */
    private val PRESS_DOWN_SPEC = SpringSpec(1.0f, 3800f)

    /**
     * The spring for one role.
     *
     * A spring's period goes as 1/sqrt(stiffness), so running everything k times slower means
     * dividing stiffness by k squared. The damping ratio is left alone: it sets how much the
     * spring overshoots, which is character rather than speed, and the multiplier is a speed knob.
     *
     * [SpringRole.PRESS_DOWN] is exempt. At 3x its stiffness would fall to about 420 and the key
     * would sink over roughly 200 ms, trailing the finger — the opposite of what the press is for.
     */
    fun spec(profile: MotionProfile, role: SpringRole, multiplier: Float): SpringSpec {
        if (role == SpringRole.PRESS_DOWN) return PRESS_DOWN_SPEC
        val base = (if (profile == MotionProfile.STANDARD) STANDARD else EXPRESSIVE).getValue(role)
        return base.copy(stiffness = base.stiffness / (multiplier * multiplier))
    }

    /** The delay before the [index]th sibling starts, capped at [MAX_STAGGER_INDEX]. */
    fun staggerMs(index: Int, multiplier: Float): Long =
        (STAGGER_MS * min(index, MAX_STAGGER_INDEX) * multiplier).roundToLong()

    /**
     * Whether swapping [previous] for [next] is a layout change worth animating.
     *
     * `KeyboardView.setKeyboard` is not a layout-switch signal: `KeyboardState.setShifted` and
     * `updateAlphabetShiftState` rebuild the keyboard with a different `KeyboardElement` on every
     * shift press, every auto-capitalisation at a sentence start, every unshift after it and every
     * caret move. Animating all of those would have the board re-rising mid-sentence.
     *
     * So only a change of **category** animates. The four alphabet elements are one category, as
     * are the two symbols ones and the four number ones, which is what makes a shift invisible
     * here. A rebuild with the same element — an orientation change, a subtype switch — is not a
     * change, and neither is the first keyboard of a session, which has no previous element.
     */
    fun animatesBetween(previous: KeyboardElement?, next: KeyboardElement): Boolean =
        previous != null && categoryOf(previous) != categoryOf(next)

    private enum class LayoutCategory { ALPHABET, SYMBOLS, NUMBER, DPAD, EMOJI, CLIPBOARD }

    private fun categoryOf(element: KeyboardElement): LayoutCategory = when {
        element.isAlphabet -> LayoutCategory.ALPHABET
        element == KeyboardElement.SYMBOLS || element == KeyboardElement.SYMBOLS_SHIFTED ->
            LayoutCategory.SYMBOLS
        element.isNumberLayout -> LayoutCategory.NUMBER
        element == KeyboardElement.DPAD -> LayoutCategory.DPAD
        element.isEmojiLayout -> LayoutCategory.EMOJI
        else -> LayoutCategory.CLIPBOARD
    }

    /**
     * The active theme's motion, resolved.
     *
     * Motion is off when the theme says `"none"` **or** when the system animation scale is zero,
     * which is what Android's "Remove animations" accessibility setting and the developer-options
     * animation scale both write. That is the platform's equivalent of the prototype's
     * `@media (prefers-reduced-motion: reduce)` block.
     *
     * Call this once per keyboard build and hold the result. It reads preferences and a content
     * provider, so it has no business being called per key per frame.
     */
    fun of(context: Context): Motion {
        val tokens = ThemeResolver.motion(context)
        val profile = profileOf(tokens?.profile)
        val scale = Settings.Global.getFloat(
            context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        return Motion(
            profile = profile,
            multiplier = multiplierOf(tokens?.durationMultiplier),
            enabled = profile != MotionProfile.NONE && scale != 0f,
        )
    }

    /**
     * The profile a theme's stored string names.
     *
     * Trims and lowercases first, because a `.kbtheme` is a text file somebody can edit by hand.
     * `"soft"` is an alias for [MotionProfile.EXPRESSIVE]: the presets seeded before this work
     * existed wrote that name, and they are on the phone already. Anything unrecognised, and
     * nothing at all, means Expressive — the fork's default.
     */
    fun profileOf(raw: String?): MotionProfile = when (raw?.trim()?.lowercase()) {
        "expressive", "soft" -> MotionProfile.EXPRESSIVE
        "standard" -> MotionProfile.STANDARD
        "none" -> MotionProfile.NONE
        else -> MotionProfile.EXPRESSIVE
    }

    /**
     * The speed multiplier a theme's stored value names, made safe.
     *
     * A stiffness is divided by the square of this, so a zero or a NaN arriving from a hand-edited
     * bundle would give a spring that never settles. Anything missing or non-finite is 1.0, and the
     * rest is clamped.
     */
    fun multiplierOf(raw: Float?): Float {
        val value = if (raw == null || !raw.isFinite()) 1.0f else raw
        return value.coerceIn(MIN_MULTIPLIER, MAX_MULTIPLIER)
    }
}
