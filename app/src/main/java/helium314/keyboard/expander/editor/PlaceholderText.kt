// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.expander.editor

import helium314.keyboard.expander.form.SnippetSum
import kotlin.math.abs

/** Writes the placeholders for the insert buttons. Null while there is not enough filled in. */
object PlaceholderText {
    private const val MOST_DAYS = 9999

    fun question(label: String, default: String, remembers: Boolean): String? {
        val start = clean(default)
        // With a default the label begins behind the last colon, so it cannot have one of its own.
        val name = clean(label).let { if (start.isEmpty()) it else it.replace(":", "") }
        if (name.isEmpty()) return null
        return "{input" + (if (remembers) " last" else "") + (if (start.isEmpty()) "" else "=$start") + ":$name}"
    }

    /** One option to a line. */
    fun choice(lines: String): String? {
        val options = lines.lines().map { clean(it).replace('|', '/') }.filter { it.isNotEmpty() }
        return if (options.size < 2) null else options.joinToString("|", "{choice:", "}")
    }

    /** [days] from today, as it was typed; empty is today. */
    fun date(pattern: String, days: String): String? {
        val shift = if (days.isBlank()) 0 else days.trim().toIntOrNull() ?: return null
        if (abs(shift) > MOST_DAYS) return null
        val offset = if (shift == 0) "" else (if (shift > 0) "+" else "-") + abs(shift) + "d"
        return "{date" + offset + (if (pattern.isEmpty()) "" else ":$pattern") + "}"
    }

    /** [labels] are the questions that the sum can count with. */
    fun sum(text: String, labels: List<String>): String? {
        val sum = clean(text).replace('×', '*').replace('÷', '/').replace('−', '-').replace(Regex(" *([*/+()-]) *"), "$1")
        val result = SnippetSum.work(sum, null) { name -> if (labels.any { it.trim().equals(name, true) }) "1" else null }
        return if (result is SnippetSum.Result.Value) "{calc:$sum}" else null
    }

    private fun clean(text: String) = text.filterNot { it == '{' || it == '}' || it == '\n' }.trim()
}
