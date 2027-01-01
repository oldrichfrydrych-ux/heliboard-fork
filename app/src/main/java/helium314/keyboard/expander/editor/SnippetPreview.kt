// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.expander.editor

import android.content.Context
import helium314.keyboard.expander.CURSOR_MARKER
import helium314.keyboard.expander.Snippet
import helium314.keyboard.expander.form.FormField
import helium314.keyboard.expander.form.SnippetFormParser
import helium314.keyboard.expander.form.SnippetSum
import helium314.keyboard.expander.resolvePlaceholders
import helium314.keyboard.latin.R

/**
 * What a snippet would insert, before anybody has answered its questions.
 *
 * The clipboard is named and not read: Android tells the user about every reading of it, and here
 * that would be with every letter they type.
 */
object SnippetPreview {
    /** [isAsked] is for the name of something that is not known yet. */
    data class Part(val text: String, val isAsked: Boolean = false)

    /** The same as one piece of text, for a list. */
    fun text(context: Context, text: String, others: List<Snippet>) = of(context, text, others).joinToString("") { it.text }

    fun of(context: Context, text: String, others: List<Snippet>): List<Part> {
        val clipboard = context.getString(R.string.tactus_chip_clipboard)
        val nested = others.map { it.copy(expansion = it.expansion.replace("{clipboard}", clipboard)) }
        val inputs = SnippetFormParser.fields(text).filter { it.kind == FormField.Kind.INPUT }
        val parts = mutableListOf<Part>()
        var at = 0
        for (chip in Chips.of(text)) {
            parts += Part(text.substring(at, chip.start))
            at = chip.end
            parts += when (chip) {
                is Chip.Question -> question(context, chip.field)
                is Chip.Sum -> {
                    val result = SnippetSum.work(chip.sum.text, chip.sum.decimals) { name ->
                        inputs.firstOrNull { SnippetFormParser.sameLabel(it.label, name) }?.let { it.default.orEmpty() }
                    }
                    (result as? SnippetSum.Result.Value)?.let { Part(it.text) } ?: Part(chip.label(context.resources), true)
                }
                is Chip.Value -> when (chip.name) {
                    "clipboard", "selection" -> Part(chip.label(context.resources), true)
                    "cursor" -> Part("")
                    else -> {
                        val written = text.substring(chip.start, chip.end)
                        // A pattern is only half there while it is being typed.
                        Part(runCatching { resolvePlaceholders(written, context, snippets = nested) }.getOrDefault(written)
                            .replace(CURSOR_MARKER, ""))
                    }
                }
            }
        }
        parts += Part(text.substring(at))
        return parts.filter { it.text.isNotEmpty() }
    }

    private fun question(context: Context, field: FormField): Part = when {
        field.kind == FormField.Kind.CHOICE -> Part(field.choices.first())
        !field.default.isNullOrEmpty() -> Part(field.default)
        else -> Part(field.label.ifBlank { context.getString(R.string.tactus_chip_question) }, true)
    }
}
