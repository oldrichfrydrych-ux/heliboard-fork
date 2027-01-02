// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.theming.settings

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import helium314.keyboard.theming.KbTheme
import helium314.keyboard.theming.ThemeStore

/** Width and height of a thumbnail. Fixed so the names beside them line up, whatever gap scale a
 *  theme sets; [SCALE] is chosen to fill it without clipping at the widest supported gap. */
private const val SCALE = 0.3f
private val WIDTH = 68.dp
private val HEIGHT = 52.dp

/**
 * The picker's per-theme swatch: the same mock keyboard [ThemePreview] draws, shrunk to sit beside
 * a theme name.
 *
 * At this size the letters are a smudge rather than text — what it is for is the palette, the
 * corner radius and the key gap, which is what you cannot tell from a name. Nothing is drawn at
 * all for a theme whose colours will not resolve, rather than something misleading.
 */
@Composable
fun ThemeThumbnail(themeName: String, night: Boolean, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val colors = themePreviewColors(ctx, themeName, night) ?: return
    val theme = remember(themeName) { ThemeStore.get(ctx, themeName) ?: KbTheme() }
    Box(
        modifier
            .width(WIDTH)
            .height(HEIGHT)
            .clip(RoundedCornerShape(4.dp))
    ) {
        ThemePreview(colors, theme, Modifier.fillMaxSize(), scale = SCALE, showSuggestions = false)
    }
}
