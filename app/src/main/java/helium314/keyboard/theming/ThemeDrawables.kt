// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.theming

import android.R.attr
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import helium314.keyboard.keyboard.KeyboardTheme
import helium314.keyboard.latin.common.ColorType
import helium314.keyboard.latin.settings.Settings

/**
 * Builds a key background in code so a theme can set its corner radius.
 *
 * Radius is the one shape token that is not a preference anywhere: upstream bakes it into static
 * XML, and the drawables are not uniform —
 * `btn_keyboard_key_normal_lxx_base_border` is 5dp, the Rounded border variant 10dp, its
 * functional variant 500dp (a pill), the borderless Material default is a bare `@color` with no
 * shape at all, and Holo is 9-patch PNGs. Mutating them at runtime would need
 * `StateListDrawable.getStateDrawable`, which is API 29 while `minSdk` is 21.
 *
 * So when a theme sets a radius this builds the state list instead. Two things it must respect:
 *
 *  - **White base.** Colour arrives later as `DrawableCompat.setTintList` with
 *    [android.graphics.PorterDuff.Mode.MULTIPLY] (`Colors.setColor`), and multiplying by white is
 *    the identity, so any other base colour would tint to the wrong shade.
 *  - **Upstream's state order.** A [StateListDrawable] returns the first matching entry, so the
 *    entries go in the order the XML selector declares them, and a non-pressed `state_empty` is
 *    transparent exactly as `@android:color/transparent` is there.
 *
 * Only radius is handled here. The 1dp bottom bevel that the bordered XML drawables layer
 * underneath is not reproduced, so a key with an explicit radius loses it; `borderWidthDp` is a
 * separate token and not part of this.
 */
object ThemeDrawables {
    /** Whether a radius can be expressed at all for this style and border setting.
     *
     *  True only where rounding already exists: the bordered Material and Rounded styles. Holo is
     *  9-patch PNGs, and the borderless variants are a bare colour with no shape, so giving them
     *  rounding they never had would change the look of styles nobody asked to change. The editor
     *  disables the control when this is false. */
    fun supportsRadius(themeStyle: String, hasBorders: Boolean): Boolean =
        hasBorders && (themeStyle == KeyboardTheme.STYLE_MATERIAL || themeStyle == KeyboardTheme.STYLE_ROUNDED)

    /**
     * The key background to use instead of the XML one, or null to leave the XML drawable alone.
     *
     * Null unless the active theme sets a radius and [supportsRadius] allows it, so an unthemed
     * keyboard renders exactly as before and there is no API gate anywhere.
     *
     * Limited to the four key backgrounds on the main keyboard — letters, functional keys, the
     * action key and the spacebar. The popup panel, the suggestion word and the popup-keys
     * backgrounds share the same `keyBackground` attribute but keep their own radii in v1, since
     * the spec's token is a *key* corner radius. Leaving the action key and spacebar out would
     * have been worse than leaving them alone: in the Rounded border style the action key is a
     * 500dp pill and the spacebar 10dp, so a 20dp radius would have given 20dp letters beside a
     * pill Enter.
     */
    fun appliesTo(color: ColorType): Boolean = when (color) {
        ColorType.KEY_BACKGROUND,
        ColorType.FUNCTIONAL_KEY_BACKGROUND,
        ColorType.ACTION_KEY_BACKGROUND,
        ColorType.SPACE_BAR_BACKGROUND,
        -> true
        else -> false
    }

    fun themedKeyBackground(color: ColorType, themeStyle: String, hasBorders: Boolean): Drawable? {
        if (!appliesTo(color)) return null
        if (!supportsRadius(themeStyle, hasBorders)) return null
        val context = Settings.getCurrentContext()
        val radiusDp = ThemeResolver.active(context)?.shape?.keyRadiusDp ?: return null
        return roundedKeyBackground(radiusDp, context)
    }

    fun roundedKeyBackground(radiusDp: Float, context: Context): StateListDrawable {
        val radiusPx = radiusDp * context.resources.displayMetrics.density

        fun shape(color: Int) = GradientDrawable().apply {
            this.shape = GradientDrawable.RECTANGLE
            setColor(color)
            cornerRadius = radiusPx
        }

        // Same order as btn_keyboard_key_rounded_base.xml: action keys, toggle keys, empty keys,
        // then normal. Each entry gets its own instance so state changes swap drawables the way
        // the XML selector does.
        return StateListDrawable().apply {
            addState(intArrayOf(attr.state_active, attr.state_pressed), shape(Color.WHITE))
            addState(intArrayOf(attr.state_active), shape(Color.WHITE))
            addState(intArrayOf(attr.state_checkable, attr.state_checked, attr.state_pressed), shape(Color.WHITE))
            addState(intArrayOf(attr.state_checkable, attr.state_pressed), shape(Color.WHITE))
            addState(intArrayOf(attr.state_checkable, attr.state_checked), shape(Color.WHITE))
            addState(intArrayOf(attr.state_checkable), shape(Color.WHITE))
            addState(intArrayOf(attr.state_empty, attr.state_pressed), shape(Color.WHITE))
            addState(intArrayOf(attr.state_empty), shape(Color.TRANSPARENT))
            addState(intArrayOf(attr.state_pressed), shape(Color.WHITE))
            addState(intArrayOf(), shape(Color.WHITE))
        }
    }
}
