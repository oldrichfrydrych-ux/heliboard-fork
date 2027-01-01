// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.expander.editor

import android.content.res.Resources
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import helium314.keyboard.expander.PLACEHOLDER_REGEX
import helium314.keyboard.expander.form.FormField
import helium314.keyboard.expander.form.FormSum
import helium314.keyboard.expander.form.SnippetFormParser
import helium314.keyboard.latin.R
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** One placeholder of a snippet's text, from [start] until [end]. */
sealed class Chip(val start: Int, val end: Int) {
    class Question(val field: FormField) : Chip(field.start, field.end)
    class Sum(val sum: FormSum) : Chip(sum.start, sum.end)
    class Value(start: Int, end: Int, val name: String, val offset: String, val argument: String) : Chip(start, end)

    /** What it is called in the editor. */
    fun label(res: Resources): String = when (this) {
        is Question -> when {
            field.kind == FormField.Kind.CHOICE -> res.getString(R.string.tactus_chip_choice,
                field.choices.joinToString(", ") { it.ifEmpty { "–" } })
            else -> field.label.ifBlank { res.getString(R.string.tactus_chip_question) } +
                (field.default?.takeIf { it.isNotEmpty() }?.let { " ($it)" } ?: "")
        }
        is Sum -> res.getString(R.string.tactus_chip_sum, inPrint(sum.text))
        is Value -> when (name) {
            "date" -> res.getString(R.string.tactus_chip_date) + shifted(res) + example()
            "time" -> res.getString(R.string.tactus_chip_time) + example()
            "clipboard" -> res.getString(R.string.tactus_chip_clipboard)
            "cursor" -> res.getString(R.string.tactus_chip_cursor)
            "selection" -> res.getString(R.string.tactus_chip_selection)
            else -> res.getString(R.string.tactus_chip_snippet, argument)
        }
    }.let { if (it.length > LONGEST) it.take(LONGEST - 1).trimEnd() + "…" else it }

    private fun Value.shifted(res: Resources): String {
        val amount = offset.drop(1).dropLast(1).toIntOrNull() ?: return ""
        val unit = when (offset.last()) {
            'd' -> R.plurals.tactus_chip_days
            'w' -> R.plurals.tactus_chip_weeks
            'm' -> R.plurals.tactus_chip_months
            else -> R.plurals.tactus_chip_years
        }
        return (if (offset[0] == '-') " − " else " + ") + res.getQuantityString(unit, amount, amount)
    }

    /** A pattern says little to most people; what it makes of now says it all. */
    private fun Value.example(): String = if (argument.isBlank()) "" else
        " (" + runCatching { SimpleDateFormat(argument, Locale.getDefault()).format(Date()) }.getOrDefault(argument) + ")"

    private companion object {
        const val LONGEST = 40

        /** An operator with something to work on before it, which the sign of a number does not have. */
        val BETWEEN_TWO = Regex("(?<=[^ (+−×÷]) *([+−×÷]) *")

        fun inPrint(sum: String) = sum.replace('*', '×').replace('/', '÷').replace('-', '−').replace(BETWEEN_TWO, " $1 ")
    }
}

/**
 * The placeholders of a snippet as pieces that are named, moved over and deleted whole.
 *
 * What is stored stays the text with its `{…}`, so nothing here has to be saved, and a snippet
 * written in an older version is shown the same way.
 */
object Chips {
    fun of(text: String): List<Chip> {
        val asked = SnippetFormParser.fields(text).map { Chip.Question(it) } + SnippetFormParser.sums(text).map { Chip.Sum(it) }
        val values = PLACEHOLDER_REGEX.findAll(text).mapNotNull { match ->
            val (name, offset, argument) = match.destructured
            // The two that the resolver leaves in the text as written.
            if (offset.isNotEmpty() && name != "date" || name == "selection" && argument.isNotEmpty()) null
            else Chip.Value(match.range.first, match.range.last + 1, name, offset, argument)
        }.filter { value -> asked.none { it.start < value.end && value.start < it.end } }
        return (asked + values).sortedBy { it.start }
    }

    /** What the field holds after an edit from [old] to [new], with no chip left in pieces. */
    fun settle(old: TextFieldValue, new: TextFieldValue): TextFieldValue {
        if (old.text == new.text) return new.copy(selection = around(of(new.text), old.selection, new.selection))
        // What went and what came. The cursor stands behind what came, which tells apart the cases
        // where the letters alone would fit in two places.
        val sameEnd = new.text.length - new.selection.max
        val fits = sameEnd <= old.text.length && old.text.endsWith(new.text.substring(new.selection.max))
        val tail = if (fits) sameEnd else old.text.commonSuffixWith(new.text).length
        val shorter = minOf(old.text.length, new.text.length) - tail
        val head = old.text.commonPrefixWith(new.text).length.coerceAtMost(shorter)
        val goneEnd = old.text.length - tail
        val broken = of(old.text).filter { chip ->
            if (goneEnd == head) chip.start < head && head < chip.end
            else chip.start < goneEnd && head < chip.end && !(head <= chip.start && chip.end <= goneEnd)
        }
        if (broken.isEmpty()) return new
        val from = minOf(head, broken.first().start)
        val to = maxOf(goneEnd, broken.last().end)
        val came = new.text.substring(head, new.text.length - tail)
        return TextFieldValue(old.text.replaceRange(from, to, came), TextRange(from + came.length))
    }

    /** [placeholder] in place of the selection. */
    fun insert(value: TextFieldValue, placeholder: String) = TextFieldValue(
        value.text.replaceRange(value.selection.min, value.selection.max, placeholder),
        TextRange(value.selection.min + placeholder.length),
    )

    /** A snippet has one place for the cursor, so the one that is there moves. */
    fun insertCursorPlace(value: TextFieldValue): TextFieldValue {
        val put = insert(value, NEW_PLACE)
        val text = put.text.replace(CURSOR, "")
        val at = text.indexOf(NEW_PLACE)
        return TextFieldValue(text.replace(NEW_PLACE, CURSOR), TextRange(at + CURSOR.length))
    }

    private fun around(chips: List<Chip>, old: TextRange, new: TextRange): TextRange {
        fun inside(at: Int) = chips.firstOrNull { it.start < at && at < it.end }
        if (new.collapsed) {
            val chip = inside(new.start) ?: return new
            return TextRange(if (new.start < old.start) chip.start else chip.end)
        }
        val min = inside(new.min)?.start ?: new.min
        val max = inside(new.max)?.end ?: new.max
        return if (new.reversed) TextRange(max, min) else TextRange(min, max)
    }

    private const val CURSOR = "{cursor}"
    private const val NEW_PLACE = "\u0000cursor\u0000"
}
