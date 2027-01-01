// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.theming.settings

import androidx.compose.ui.semantics.clearAndSetSemantics
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import helium314.keyboard.keyboard.KeyboardTheme
import helium314.keyboard.latin.common.ColorType
import helium314.keyboard.latin.settings.Defaults
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.prefs
import helium314.keyboard.theming.KbTheme
import helium314.keyboard.theming.RoundedStyle

/**
 * A small keyboard drawn from a theme, so the editor can show the effect of each token and the
 * picker can show what a theme name actually looks like.
 *
 * Deliberately a Compose mock rather than a real `KeyboardView` in an `AndroidView`. A real view
 * would be truer, but it needs an IME context and the whole keyboard-building path, which is
 * heavy to run inside a settings screen and would drag the live preview through
 * `KeyboardSwitcher`. The tokens this shows — radius, gap, label and hint size, hint placement,
 * and the colours — are the ones a mock can reproduce faithfully.
 *
 * [scale] multiplies every dimension at once, so the same renderer serves the full-width preview
 * and the picker's thumbnail; nothing here is a separate miniature that could drift from it.
 */
@Composable
fun ThemePreview(
    colors: ThemePreviewColors,
    theme: KbTheme,
    modifier: Modifier = Modifier,
    scale: Float = 1f,
    showSuggestions: Boolean = true,
) {
    val radius = ((theme.shape.keyRadiusDp ?: 8f) * scale).dp
    val gap = (2f * (theme.shape.keyGapScale ?: 1f) * scale).dp
    val labelSize = (15f * (theme.typography.labelScale ?: 1f) * scale).sp
    val hintSize = (9f * (theme.typography.hintScale ?: 1f) * scale).sp
    val labelWeight = if (theme.typography.labelBold == true) FontWeight.Bold else FontWeight.Normal
    val keyHeight = (34f * (theme.shape.keyboardHeightScale ?: 1f) * scale).dp
    // the same fork default as KeyboardView: centred unless the theme explicitly says otherwise
    val hintAlignment = if (theme.typography.hintCentered != false) Alignment.TopCenter else Alignment.TopEnd

    @Composable
    fun key(label: String, hint: String?, background: Color, text: Color, weightInRow: Float) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .padding(gap)
                .height(keyHeight)
                .then(if (weightInRow > 0f) Modifier.width((28f * weightInRow * scale).dp) else Modifier)
                .background(background, RoundedCornerShape(radius)),
        ) {
            // a line as tall as its letters, or a thumbnail's line is taller than the key and is cut off
            Text(label, color = text, fontSize = labelSize, lineHeight = labelSize, fontWeight = labelWeight, softWrap = false)
            if (hint != null) {
                Text(
                    hint,
                    color = colors.hint,
                    fontSize = hintSize,
                    lineHeight = hintSize,
                    modifier = Modifier.align(hintAlignment).padding(horizontal = 3.dp * scale),
                )
            }
        }
    }

    Column(
        modifier = modifier
            .clearAndSetSemantics { } // a picture: a screen reader would read out every key
            .background(colors.background)
            .padding(vertical = 6.dp * scale),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (showSuggestions) {
            Text(
                "děkuji   ·   dobrý den   ·   see you",
                color = colors.suggestion,
                fontSize = 11.sp * scale,
                modifier = Modifier.padding(bottom = 4.dp * scale),
            )
        }
        listOf("qwertz" to "12345", "asdfg" to null, "yxcvb" to null).forEach { (row, hints) ->
            Row(horizontalArrangement = Arrangement.Center) {
                row.forEachIndexed { i, c ->
                    key(c.toString(), hints?.getOrNull(i)?.toString(), colors.key, colors.label, 1f)
                }
            }
        }
        Row(horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            key("?123", null, colors.functionalKey, colors.label, 1.6f)
            key("", null, colors.key, colors.label, 4f)
            key("↵", null, colors.accent, colors.label, 1.6f)
        }
    }
}

/** The colours the preview needs, resolved from a theme name by [themePreviewColors]. */
data class ThemePreviewColors(
    val background: Color,
    val key: Color,
    val functionalKey: Color,
    val label: Color,
    val hint: Color,
    val accent: Color,
    val suggestion: Color,
)

/**
 * Resolves a theme name to the colours the keyboard would really draw with it, for the given
 * slot.
 *
 * It goes through `KeyboardTheme.getThemeColors` — the same call the keyboard itself makes —
 * rather than reading `user_colors_*` directly, because a name can also be one of upstream's
 * sixteen built-ins or Material You, whose colours are derived at runtime and stored nowhere. A
 * preview built from the stored colours alone shows a plausible-looking derivation of its own for
 * those, which is wrong in a way that is hard to notice.
 *
 * Returns null when the name resolves to nothing usable — a user theme whose stored JSON is
 * corrupt, which `readUserColors` throws on. Callers draw no preview rather than a wrong one.
 */
fun themePreviewColors(context: Context, themeName: String, night: Boolean): ThemePreviewColors? {
    val prefs = context.prefs()
    val style = RoundedStyle.style(context, themeName, prefs.getString(Settings.PREF_THEME_STYLE, Defaults.PREF_THEME_STYLE)!!)
    val colors = runCatching {
        KeyboardTheme.getThemeColors(themeName, style, context, prefs, night)
    }.getOrNull() ?: return null
    return ThemePreviewColors(
        background = Color(colors.get(ColorType.MAIN_BACKGROUND)),
        key = Color(colors.get(ColorType.KEY_BACKGROUND)),
        functionalKey = Color(colors.get(ColorType.FUNCTIONAL_KEY_BACKGROUND)),
        label = Color(colors.get(ColorType.KEY_TEXT)),
        hint = Color(colors.get(ColorType.KEY_HINT_TEXT)),
        accent = Color(colors.get(ColorType.ACTION_KEY_BACKGROUND)),
        suggestion = Color(colors.get(ColorType.SUGGESTED_WORD)),
    )
}
