// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.theming.motion

import android.content.Context
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import helium314.keyboard.keyboard.Key
import helium314.keyboard.latin.common.ColorType
import helium314.keyboard.latin.common.Colors
import helium314.keyboard.theming.ThemeDrawables
import helium314.keyboard.theming.ThemeResolver

/**
 * The corner radius of a key that is moving.
 *
 * There is no spring here: the radius follows the scale [KeyMotion] already animates, so the size
 * and the shape cannot drift apart.
 */
object KeyShape {
    /**
     * [restPx] at full size, [pressedPx] at [MotionSpec.KEY_PRESS_SCALE], a straight line between.
     *
     * The size overshoots on the way back and the shape does not. Both ends are first limited to
     * half of [shorterSidePx], which is where drawing stops anyway; without that a large target
     * would be reached early in the press and the rest of it would show nothing.
     */
    fun radiusPx(scale: Float, restPx: Float, pressedPx: Float, shorterSidePx: Float): Float {
        val share = ((1f - scale) / (1f - MotionSpec.KEY_PRESS_SCALE)).coerceIn(0f, 1f)
        val limit = shorterSidePx / 2f
        val rest = restPx.coerceAtMost(limit)
        return rest + (pressedPx.coerceAtMost(limit) - rest) * share
    }
}

/** The choices the theme editor offers. A theme file can hold any radius in between. */
enum class PressedShape(val radiusDp: Float?) {
    UNCHANGED(null),
    SQUARER(2f),
    /** More than half the height of an ordinary key, so a pressed key ends up as a pill. */
    ROUNDER(24f),
}

/**
 * The backgrounds of keys in motion, apart from the resting ones.
 *
 * One background is shared by every key of its kind, so changing its radius for a pressed key and
 * forgetting to put it back would reshape the whole keyboard. Keys in motion therefore have a set
 * of their own, and the resting set is never touched. Built on the first press.
 */
class MovingKeyBackgrounds private constructor(
    private val context: Context,
    private val colors: Colors,
    private val restDp: Float,
    private val pressedDp: Float,
) {
    private val density = context.resources.displayMetrics.density
    private val letters by background(ColorType.KEY_BACKGROUND)
    private val functional by background(ColorType.FUNCTIONAL_KEY_BACKGROUND)
    private val spacebar by background(ColorType.SPACE_BAR_BACKGROUND)
    private val action by background(ColorType.ACTION_KEY_BACKGROUND)

    private fun background(color: ColorType) = lazy(LazyThreadSafetyMode.NONE) {
        ThemeDrawables.roundedKeyBackground(restDp, context).also { colors.setColor(it, color) }
    }

    /** The background to draw [key] with while it is at [scale]. Valid until the next call. */
    fun select(key: Key, scale: Float): Drawable {
        val background = key.selectBackgroundDrawable(letters, functional, spacebar, action)
        (background.current as? GradientDrawable)?.cornerRadius = KeyShape.radiusPx(
            scale, restDp * density, pressedDp * density, minOf(key.drawWidth, key.height).toFloat()
        )
        return background
    }

    companion object {
        /** Null when the active theme does not change the shape of a pressed key, or the style
         *  cannot show it; keys in motion are then drawn with the resting backgrounds. */
        fun of(context: Context, colors: Colors): MovingKeyBackgrounds? {
            if (!ThemeDrawables.supportsRadius(colors.themeStyle, colors.hasKeyBorders)) return null
            val theme = ThemeResolver.active(context) ?: return null
            val restDp = theme.shape.keyRadiusDp ?: return null
            val pressedDp = theme.feedback.pressedRadiusDp ?: return null
            return MovingKeyBackgrounds(context, colors, restDp, pressedDp)
        }
    }
}
