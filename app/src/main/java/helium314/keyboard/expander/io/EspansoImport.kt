// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.expander.io

import helium314.keyboard.expander.Snippet
import helium314.keyboard.expander.TriggerMode

/** Why an entry in an espanso file did not become a snippet. */
enum class EspansoSkipReason {
    /** It fires on several abbreviations (`triggers:`), and a snippet here has exactly one. */
    MULTIPLE_TRIGGERS,

    /** Its replacement is not plain text: variables, a form, an image, HTML, markdown, or a
     *  multi-line block. */
    NOT_PLAIN_TEXT,

    /** The reader could not find an abbreviation and a text in it. */
    UNRECOGNISED,
}

/** One line of the espanso import report. [label] is the entry's trigger where it had a readable
 *  one, else its position in the file, so the person can find it. */
data class EspansoSkip(val label: String, val reason: EspansoSkipReason)

/**
 * What an espanso file offered: [snippets] to import, [skipped] to report, and [withVariables] —
 * how many of [snippets] carry `{{…}}`, which does nothing here and is worth saying out loud.
 */
data class EspansoResult(
    val snippets: List<Snippet>,
    val skipped: List<EspansoSkip>,
    val withVariables: Int,
)

/**
 * Reads the basic abbreviation/text pairs out of an espanso file — and only those.
 *
 * This is **not** a YAML parser. It is a line scan over the one shape the assignment asks for: a
 * `matches:` list whose entries carry a scalar `trigger:` and a scalar `replace:`. A YAML library
 * would read the whole format, and was ruled out deliberately (CLAUDE.md: no new dependency for
 * this). Everything beyond that shape is skipped and reported, which is the price of the decision
 * and the reason the report is a goal rather than a nicety.
 *
 * A regex would be the obvious tool and is the wrong one: Android's regex engine and the JVM's do
 * not agree on everything, and this fork has already been taken down once by a pattern that the
 * test machine accepted and the phone did not (see `Placeholders.kt`). A parser that only fails on
 * the phone is the worst kind, so this one uses no patterns at all.
 */
object EspansoImport {
    /** Keys whose presence means the entry is not plain text, whatever else it holds. */
    private val NOT_PLAIN_TEXT_KEYS = setOf("vars", "form", "image_path", "html", "markdown")

    fun read(text: String): EspansoResult {
        val lines = text.replace("\r\n", "\n").replace('\r', '\n').split('\n')
        val section = matchesSection(lines) ?: return EspansoResult(emptyList(), emptyList(), 0)

        val snippets = mutableListOf<Snippet>()
        val skipped = mutableListOf<EspansoSkip>()
        var withVariables = 0

        entriesIn(section).forEachIndexed { index, entry ->
            val keys = keysOf(entry)
            val trigger = keys["trigger"]?.let { scalar(it) }
            val replace = keys["replace"]
            val label = trigger?.takeIf { it.isNotEmpty() }
                ?: keys["triggers"]?.let { firstOfInlineList(it) }
                ?: "entry ${index + 1}"
            when {
                keys.containsKey("triggers") ->
                    skipped += EspansoSkip(label, EspansoSkipReason.MULTIPLE_TRIGGERS)
                keys.keys.any { it in NOT_PLAIN_TEXT_KEYS } ->
                    skipped += EspansoSkip(label, EspansoSkipReason.NOT_PLAIN_TEXT)
                replace != null && isBlockScalar(replace) ->
                    skipped += EspansoSkip(label, EspansoSkipReason.NOT_PLAIN_TEXT)
                trigger.isNullOrEmpty() || replace == null ->
                    skipped += EspansoSkip(label, EspansoSkipReason.UNRECOGNISED)
                else -> {
                    val expansion = scalar(replace)
                    snippets += Snippet(trigger, expansion, TriggerMode.ON_DELIMITER)
                    if (expansion.contains("{{")) withVariables++
                }
            }
        }
        return EspansoResult(snippets, skipped, withVariables)
    }

    /** The lines indented under the file's `matches:` key, or null where there is no such key. */
    private fun matchesSection(lines: List<String>): List<String>? {
        val start = lines.indexOfFirst { it.trim() == "matches:" }
        if (start < 0) return null
        val indent = indentOf(lines[start])
        val section = mutableListOf<String>()
        for (line in lines.drop(start + 1)) {
            if (line.isBlank()) { section += line; continue }
            if (indentOf(line) <= indent) break
            section += line
        }
        return section
    }

    /** Splits a `matches:` section into entries. An entry begins at a `- ` and takes every line
     *  indented past it; the dash itself becomes blanks so its first key lines up with the rest. */
    private fun entriesIn(section: List<String>): List<List<String>> {
        val entries = mutableListOf<MutableList<String>>()
        var entryIndent = -1
        for (line in section) {
            if (line.isBlank()) continue
            val indent = indentOf(line)
            val isNew = line.trimStart().startsWith("- ") && (entryIndent < 0 || indent <= entryIndent)
            if (isNew) {
                entryIndent = indent
                entries += mutableListOf(line.replaceFirst("- ", "  "))
            } else if (entries.isNotEmpty() && indent > entryIndent) {
                entries.last() += line
            }
        }
        return entries
    }

    /** An entry's own keys: the lines at its shallowest indent, split on the first `:` outside
     *  quotes. Deeper lines belong to whichever key they hang under, and are not read. */
    private fun keysOf(entry: List<String>): Map<String, String> {
        val content = entry.filter { it.isNotBlank() }
        val keyIndent = content.minOfOrNull { indentOf(it) } ?: return emptyMap()
        val keys = LinkedHashMap<String, String>()
        for (line in content) {
            if (indentOf(line) != keyIndent) continue
            val colon = colonOutsideQuotes(line) ?: continue
            keys[line.substring(0, colon).trim()] = line.substring(colon + 1).trim()
        }
        return keys
    }

    private fun indentOf(line: String) = line.takeWhile { it == ' ' }.length

    private fun colonOutsideQuotes(line: String): Int? {
        var quote = ' '
        line.forEachIndexed { i, c ->
            when {
                quote != ' ' -> if (c == quote) quote = ' '
                c == '"' || c == '\'' -> quote = c
                c == ':' -> return i
            }
        }
        return null
    }

    /** `|`, `>` and their `-`/`+` forms all mean "the text is on the following lines". */
    private fun isBlockScalar(value: String) = value.startsWith("|") || value.startsWith(">")

    /** The first element of an inline list such as `[":a", ":b"]`, for naming a skipped entry. */
    private fun firstOfInlineList(value: String): String? =
        value.removePrefix("[").substringBefore(',').substringBefore(']')
            .trim().let { scalar(it) }.takeIf { it.isNotEmpty() }

    /**
     * One scalar value, by its quoting style. Double-quoted understands `\n`, `\t`, `\\` and `\"`,
     * because espanso signatures are full of `\n`; single-quoted takes `''` for a quote and keeps
     * every backslash as written; a bare value ends at a ` #` comment.
     */
    private fun scalar(value: String): String = when {
        value.startsWith("\"") -> unescape(closedAt(value, '"'))
        value.startsWith("'") -> closedAt(value, '\'').replace("''", "'")
        else -> value.substringBefore(" #").trim()
    }

    /** The text between [value]'s opening [quote] and its closing one, anything after it dropped
     *  (a trailing comment, usually). An unterminated quote gives up and keeps the rest. */
    private fun closedAt(value: String, quote: Char): String {
        var i = 1
        while (i < value.length) {
            val c = value[i]
            if (c == '\\' && quote == '"') { i += 2; continue }
            if (c == quote) {
                // Two single quotes in a row are an escaped quote, not the end of the scalar.
                if (quote == '\'' && i + 1 < value.length && value[i + 1] == '\'') { i += 2; continue }
                return value.substring(1, i)
            }
            i++
        }
        return value.substring(1)
    }

    private fun unescape(text: String): String {
        val out = StringBuilder(text.length)
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (c != '\\' || i + 1 >= text.length) { out.append(c); i++; continue }
            when (val next = text[i + 1]) {
                'n' -> out.append('\n')
                't' -> out.append('\t')
                'r' -> out.append('\r')
                '\\' -> out.append('\\')
                '"' -> out.append('"')
                else -> out.append('\\').append(next)
            }
            i += 2
        }
        return out.toString()
    }
}
