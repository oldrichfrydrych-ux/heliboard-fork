// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.theming

import android.content.Context
import helium314.keyboard.keyboard.KeyboardTheme

/**
 * Themes that are drawn in the Rounded style with key borders, whatever the settings say.
 *
 * Borders are off by default, and without them a key is a bare colour with no shape. A theme made of
 * round keys that turn into pills would then show neither. Such a theme says so in
 * [ShapeTokens.roundedStyle], and the two settings are replaced while it is in use, not written.
 */
object RoundedStyle {
    fun style(context: Context, themeName: String?, chosen: String): String =
        if (isSetBy(context, themeName)) KeyboardTheme.STYLE_ROUNDED else chosen

    fun borders(context: Context, themeName: String?, chosen: Boolean): Boolean =
        chosen || isSetBy(context, themeName)

    private fun isSetBy(context: Context, themeName: String?): Boolean =
        themeName != null && ThemeStore.get(context, themeName)?.shape?.roundedStyle == true
}
