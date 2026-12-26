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
    /** What an input starts with, from `{input=default:Label}`; null for none. */
    val default: String? = null,
    /** Whether an input starts with the value used last time, from `{input last:Label}`. */
    val last: Boolean = false,
    /** The lowercased name that links choices to one answer, from `{choice name:a|b}`. */
    val group: String? = null,
) {
    enum class Kind { INPUT, CHOICE }
}

/** A `{calc:…}` in a template. Not a [FormField], because it asks nothing. */
data class FormSum(val text: String, val decimals: Int?, val start: Int, val end: Int)

/**
 * Reads the placeholders a form is made of out of a snippet template.
 *
 * | write | means |
 * |---|---|
 * | `{input:Label}` | ask for a text |
 * | `{input=default:Label}` | the same, starting with a default |
 * | `{input last:Label}`, `{input last=default:Label}` | the same, starting with the last value |
 * | `{choice:a\|b\|c}` | ask which one |
 * | `{choice name:a\|b}` | the same, one answer for every choice with that name |
 * | `{calc:Label*2}`, `{calc 2:Label*2}` | a sum, see [SnippetSum] |
 *
 * What stands before the colon adjusts the placeholder, as in `{date+7d:…}`. After `{input:` and
 * `{choice:` everything belongs to the label or the options, `=` and further colons included, which
 * is what keeps snippets written before the other forms existed meaning what they did.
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

    /** Something the editor warns about. The snippet can still be saved. */
    sealed interface Problem {
        /** Choices linked by [name] do not all have the same number of options. */
        data class LinkedLengths(val name: String) : Problem

        /** A sum names [label], and no field is called that. */
        data class UnknownLabel(val label: String) : Problem

        /** The sum [text] cannot be worked out. */
        data class BrokenSum(val text: String) : Problem
    }

    /** What a template holds, before [fields] leaves out the choices whose link is broken. */
    private class Scan(val fields: List<FormField>, val sums: List<FormSum>) {
        val brokenGroups: Set<String> = fields.filter { it.group != null }.groupBy { it.group!! }
            .filterValues { linked -> linked.any { it.choices.size != linked[0].choices.size } }.keys
    }

    /**
     * [template] with everything that needs no answer already worked out.
     *
     * That is a `{choice:}` with one option: the spec reads one option as not a question, so
     * it resolves straight to that value and no form is shown for it. And a sum of plain numbers.
     * Something has to do the resolving or the placeholder would reach the user's text as written.
     * Real questions, and the sums that depend on them, are left exactly as they are, for the form.
     */
    @JvmStatic
    fun answerSelfEvident(template: String): String {
        val answers = fields(template)
            .filter { it.kind == FormField.Kind.CHOICE && it.choices.size == 1 }
            .map { Triple(it.start, it.end, it.choices[0]) }
        val results = sums(template).mapNotNull { sum ->
            (SnippetSum.work(sum.text, sum.decimals) { null } as? SnippetSum.Result.Value)
                ?.let { Triple(sum.start, sum.end, it.text) }
        }
        return replaced(template, answers + results)
    }

    /** [template] with each (start, end, text) put in place, back to front so no span moves. */
    internal fun replaced(template: String, parts: List<Triple<Int, Int, String>>): String {
        if (parts.isEmpty()) return template
        val out = StringBuilder(template)
        for ((start, end, text) in parts.sortedByDescending { it.first }) out.replace(start, end, text)
        return out.toString()
    }

    /**
     * The fields of [template], in the order they appear; empty when it has none.
     *
     * Choices linked by a name but holding different numbers of options are not among them: there
     * is no second option to take from a list of one, so all of them stay in the text as written.
     */
    @JvmStatic
    fun fields(template: String): List<FormField> {
        val scan = scan(template)
        return if (scan.brokenGroups.isEmpty()) scan.fields
        else scan.fields.filter { it.group !in scan.brokenGroups }
    }

    /** The sums of [template], in the order they appear, readable or not. */
    fun sums(template: String): List<FormSum> = scan(template).sums

    /** What to warn about in [template] while it is being written. */
    fun problems(template: String): List<Problem> {
        val scan = scan(template)
        val labels = scan.fields.filter { it.kind == FormField.Kind.INPUT }.map { it.label }
        return scan.brokenGroups.map { Problem.LinkedLengths(it) } + scan.sums.mapNotNull { sum ->
            // An empty answer for every known label: only the sum itself can be wrong here.
            val result = SnippetSum.work(sum.text, sum.decimals) { name ->
                if (labels.any { sameLabel(it, name) }) "" else null
            }
            when (result) {
                is SnippetSum.Result.UnknownLabel -> Problem.UnknownLabel(result.label)
                SnippetSum.Result.Broken -> Problem.BrokenSum(sum.text)
                else -> null
            }
        }
    }

    /** Whether a sum's [name] means the field labelled [label]. */
    internal fun sameLabel(label: String, name: String) = label.trim().equals(name, ignoreCase = true)

    private fun scan(template: String): Scan {
        val fields = mutableListOf<FormField>()
        val sums = mutableListOf<FormSum>()
        var at = 0
        while (at < template.length) {
            val brace = template.indexOf('{', at)
            if (brace < 0) break
            val close = template.indexOf('}', brace)
            if (close < 0) break // Unclosed: not a field, and left in the text as written.
            val body = template.substring(brace + 1, close)
            val field = input(body, brace, close + 1) ?: choice(body, brace, close + 1)
            val sum = if (field == null) sum(body, brace, close + 1) else null
            field?.let { fields += it }
            sum?.let { sums += it }
            // Not claimed: the search goes on right after this brace, for one that is inside.
            at = if (field == null && sum == null) brace + 1 else close + 1
        }
        return Scan(fields, sums)
    }

    private fun input(body: String, start: Int, end: Int): FormField? {
        fun field(label: String, default: String?, last: Boolean) =
            FormField(FormField.Kind.INPUT, label, emptyList(), start, end, default, last)

        fun withDefault(rest: String, last: Boolean): FormField? {
            // The last colon: a default may be a time or a link, a label rarely holds one.
            val colon = rest.lastIndexOf(':')
            return if (colon < 0) null else field(rest.substring(colon + 1), rest.substring(0, colon), last)
        }

        after(body, "input:")?.let { return field(it, null, false) }
        after(body, "input last:")?.let { return field(it, null, true) }
        after(body, "input last=")?.let { return withDefault(it, true) }
        after(body, "input=")?.let { return withDefault(it, false) }
        return null
    }

    private fun choice(body: String, start: Int, end: Int): FormField? {
        // `split` keeps empty parts, which is the point: an empty alternative is a
        // legal choice meaning "leave this out", so "a|b|" offers three, not two.
        fun field(options: String, group: String?) =
            FormField(FormField.Kind.CHOICE, "", options.split('|'), start, end, group = group)

        after(body, "choice:")?.let { return field(it, null) }
        val named = after(body, "choice ") ?: return null
        val colon = named.indexOf(':')
        if (colon < 1) return null
        val name = named.substring(0, colon)
        return if (name.all { it.isLetterOrDigit() }) field(named.substring(colon + 1), name.lowercase()) else null
    }

    private fun sum(body: String, start: Int, end: Int): FormSum? {
        after(body, "calc:")?.let { return FormSum(it, null, start, end) }
        val rest = after(body, "calc ") ?: return null
        if (rest.length < 2 || rest[0] !in '0'..'6' || rest[1] != ':') return null
        return FormSum(rest.substring(2), rest[0] - '0', start, end)
    }

    private fun after(body: String, opening: String): String? =
        if (body.startsWith(opening)) body.substring(opening.length) else null
}
