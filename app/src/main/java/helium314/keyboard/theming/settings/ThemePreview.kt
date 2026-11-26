// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.theming.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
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
import helium314.keyboard.theming.KbTheme

/**
 * A small keyboard drawn from a theme, so the editor can show the effect of each token.
 *
 * Deliberately a Compose mock rather than a real `KeyboardView` in an `AndroidView`. A real view
 * would be truer, but it needs an IME context and the whole keyboard-building path, which is
 * heavy to run inside a settings screen and would drag the live preview through
 * `KeyboardSwitcher`. The tokens this shows — radius, gap, label size and weight, and the six
 * colours — are the ones a mock can reproduce faithfully.
 */
@Composable
fun ThemePreview(
    colors: ThemePreviewColors,
    theme: KbTheme,
    modifier: Modifier = Modifier,
) {
    val radius = (theme.shape.keyRadiusDp ?: 8f).dp
    val gap = (2f * (theme.shape.keyGapScale ?: 1f)).dp
    val labelSize = (15f * (theme.typography.labelScale ?: 1f)).sp
    val hintSize = (9f * (theme.typography.hintScale ?: 1f)).sp
    val weight = if (theme.typography.labelBold == true) FontWeight.Bold else FontWeight.Normal
    val keyHeight = (34f * (theme.shape.keyboardHeightScale ?: 1f)).dp

    @Composable
    fun key(label: String, hint: String?, background: Color, text: Color, weightInRow: Float) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .padding(gap)
                .height(keyHeight)
                .then(if (weightInRow > 0f) Modifier.width((28f * weightInRow).dp) else Modifier)
                .background(background, RoundedCornerShape(radius)),
        ) {
            Text(label, color = text, fontSize = labelSize, fontWeight = weight)
            if (hint != null) {
                Text(
                    hint,
                    color = colors.hint,
                    fontSize = hintSize,
                    modifier = Modifier.align(Alignment.TopEnd).padding(horizontal = 3.dp),
                )
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(colors.background)
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // suggestion strip
        Text(
            "děkuji   ·   dobrý den   ·   see you",
            color = colors.suggestion,
            fontSize = 11.sp,
            modifier = Modifier.padding(bottom = 4.dp),
        )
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

/** The six colours the preview needs, resolved from a theme name by the editor. */
data class ThemePreviewColors(
    val background: Color,
    val key: Color,
    val functionalKey: Color,
    val label: Color,
    val hint: Color,
    val accent: Color,
    val suggestion: Color,
)
