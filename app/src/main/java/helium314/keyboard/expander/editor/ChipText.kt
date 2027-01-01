// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.expander.editor

import android.content.res.Resources
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.unit.dp

/** The text of a snippet with its placeholders drawn as named chips. */
@Composable
fun ChipTextField(value: TextFieldValue, onValueChange: (TextFieldValue) -> Unit, label: String, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val res = LocalResources.current
    val shown = remember(value.text, colors, res) {
        ShownChips.of(value.text, res, colors.onPrimaryContainer)
    }
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    BasicTextField(
        value = value,
        onValueChange = { onValueChange(Chips.settle(value, it)) },
        modifier = modifier.fillMaxWidth().semantics { contentDescription = label },
        textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.onSurface, lineHeight = MaterialTheme.typography.bodyLarge.lineHeight * 1.15f),
        cursorBrush = SolidColor(colors.primary),
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        minLines = 3,
        visualTransformation = { shown.transformed },
        onTextLayout = { layout = it },
        decorationBox = { text ->
            Surface(shape = RoundedCornerShape(12.dp), color = colors.surfaceContainerHighest) {
                Box(Modifier.heightIn(min = 96.dp).padding(horizontal = 16.dp, vertical = 12.dp).drawBehind {
                    // While the text has changed and is not laid out yet, the old layout has other places.
                    layout?.takeIf { it.layoutInput.text.text == shown.transformed.text.text }?.let {
                        drawChips(it, shown, colors.primaryContainer)
                    }
                }) { text() }
            }
        },
    )
}

private fun DrawScope.drawChips(layout: TextLayoutResult, shown: ShownChips, color: Color) {
    for (chip in shown.chips) {
        for (line in layout.getLineForOffset(chip.start)..layout.getLineForOffset(chip.end - 1)) {
            val start = maxOf(chip.start, layout.getLineStart(line))
            val end = minOf(chip.end, layout.getLineEnd(line, visibleEnd = true))
            if (end <= start) continue
            val left = layout.getBoundingBox(start).left
            val right = layout.getBoundingBox(end - 1).right
            val gap = 1.dp.toPx()
            val top = layout.getLineTop(line) + gap
            drawRoundRect(
                color = color,
                topLeft = Offset(minOf(left, right), top),
                size = Size(kotlin.math.abs(right - left), layout.getLineBottom(line) - gap - top),
                cornerRadius = CornerRadius(8.dp.toPx()),
            )
        }
    }
}

/** A snippet's text as it is shown, and which place in it belongs to which place in what is stored. */
class ShownChips private constructor(val chips: List<Place>, val transformed: TransformedText) {

    /** [start] and [end] in the shown text, [from] and [to] in the stored one. */
    class Place(val start: Int, val end: Int, val from: Int, val to: Int)

    /** A place inside a chip counts as the nearer end of it. */
    private class Mapping(private val places: List<Place>) : OffsetMapping {
        override fun originalToTransformed(offset: Int): Int {
            val place = places.lastOrNull { it.from <= offset } ?: return offset
            return when {
                offset >= place.to -> place.end + offset - place.to
                offset - place.from < place.to - offset -> place.start
                else -> place.end
            }
        }

        override fun transformedToOriginal(offset: Int): Int {
            val place = places.lastOrNull { it.start <= offset } ?: return offset
            return when {
                offset >= place.end -> place.to + offset - place.end
                offset - place.start < place.end - offset -> place.from
                else -> place.to
            }
        }
    }

    companion object {
        fun of(text: String, res: Resources, color: Color): ShownChips {
            val places = mutableListOf<Place>()
            val shown: AnnotatedString = buildAnnotatedString {
                var at = 0
                for (chip in Chips.of(text)) {
                    append(text, at, chip.start)
                    val start = length
                    pushStyle(SpanStyle(color = color))
                    append("\u00A0" + chip.label(res).replace(' ', '\u00A0') + "\u00A0")
                    pop()
                    places += Place(start, length, chip.start, chip.end)
                    at = chip.end
                }
                append(text, at, text.length)
            }
            return ShownChips(places, TransformedText(shown, Mapping(places)))
        }
    }
}
