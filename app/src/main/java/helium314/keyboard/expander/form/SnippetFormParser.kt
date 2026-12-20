// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.expander.form

/**
 * One thing a snippet's form has to ask the user about.
 *
 * [start] and [end] are the placeholder's span in the template it was parsed from, as
 * `substring` bounds, so the answer can be substituted back exactly where the placeholder stood
 * without searching for it again — searching would find the wrong one when a template holds two
 * identical placeholders.
 */
data class FormField(
    val kind: Kind,
    val label: String,
    val choices: List<String>,
    val start: Int,
    val end: Int,
) {
    enum class Kind { INPUT, CHOICE }
}

/**
 * Reads `{input:Label}` and `{choice:a|b|c}` out of a snippet template.
 *
 * Hand-written scan, not a regular expression, and for a reason `Placeholders.kt` pays for at
 * length: Android's regular expressions are ICU-backed and reject a literal `}`, while the JVM's
 * engine accepts it, so a pattern tested only off the device can throw from a static initialiser
 * on the phone and take the keyboard with it. A scan behaves the same in both places. It also
 * yields the spans directly, which the insertion needs and a regular expression would report
 * separately.
 *
 * Unknown or unclosed placeholders are not claimed, so they survive into the inserted text as
 * written -- the behaviour `resolvePlaceholders` documents for everything it does not know.
 */
object SnippetFormParser {

    private const val INPUT_OPEN = "{input:"
    private const val CHOICE_OPEN = "{choice:"

    /**
     * [template] with every field that answers itself already answered.
     *
     * Today that is a `{choice:}` with one option: the spec reads one option as not a question, so
     * it resolves straight to that value and no form is shown for it. Something has to do the
     * resolving or the placeholder would reach the user's text as written. Real questions -- an
     * `{input:}`, a choice with alternatives -- are left exactly as they are, for the form.
     */
    @JvmStatic
    fun answerSelfEvident(template: String): String {
        val fields = fields(template)
        val out = StringBuilder(template)
        // Back to front, so an earlier substitution cannot move a later span.
        for (field in fields.reversed()) {
            if (field.kind == FormField.Kind.CHOICE && field.choices.size == 1) {
                out.replace(field.start, field.end, field.choices[0])
            }
        }
        return out.toString()
    }

    /** The fields of [template], in the order they appear; empty when it has none. */
    @JvmStatic
    fun fields(template: String): List<FormField> {
        val fields = mutableListOf<FormField>()
        var at = 0
        while (at < template.length) {
            val brace = template.indexOf('{', at)
            if (brace < 0) break
            val kind = when {
                template.startsWith(INPUT_OPEN, brace) -> FormField.Kind.INPUT
                template.startsWith(CHOICE_OPEN, brace) -> FormField.Kind.CHOICE
                else -> {
                    at = brace + 1
                    continue
                }
            }
            val bodyStart = brace + if (kind == FormField.Kind.INPUT) INPUT_OPEN.length else CHOICE_OPEN.length
            val close = template.indexOf('}', bodyStart)
            if (close < 0) break // Unclosed: not a field, and left in the text as written.
            val body = template.substring(bodyStart, close)
            fields.add(
                FormField(
                    kind = kind,
                    label = if (kind == FormField.Kind.INPUT) body else "",
                    // `split` keeps empty parts, which is the point: an empty alternative is a
                    // legal choice meaning "leave this out", so "a|b|" offers three, not two.
                    choices = if (kind == FormField.Kind.CHOICE) body.split('|') else emptyList(),
                    start = brace,
                    end = close + 1,
                )
            )
            at = close + 1
        }
        return fields
    }
}
