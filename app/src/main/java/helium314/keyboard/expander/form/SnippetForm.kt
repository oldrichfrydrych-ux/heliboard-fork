// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.expander.form

/**
 * The state of one open snippet form: the fields, which is being answered, and what has been
 * answered so far.
 *
 * Deliberately free of Android types. Every rule of the feature lives here, so every rule can be
 * tested on the JVM; the strip only draws what this reports and the controller only routes
 * keystrokes into it.
 *
 * Nothing here touches the user's field. The answers stay in this object until [resolved] is asked
 * for, which is the whole point of the design: cancelling or losing focus throws this away and the
 * text was never anywhere else.
 */
class SnippetForm(val template: String, val fields: List<FormField>) {

    private val typed = MutableList(fields.size) { "" }
    private val answered = MutableList(fields.size) { false }

    /** The field the next keystroke or choice applies to. */
    var activeIndex: Int = 0
        private set

    init {
        // A choice with one option is not a question -- the spec's own words -- so it is answered
        // before the form is ever shown. A form made only of those has nothing to ask and the
        // controller declines to open it.
        fields.forEachIndexed { i, field ->
            if (field.kind == FormField.Kind.CHOICE && field.choices.size == 1) {
                typed[i] = field.choices[0]
                answered[i] = true
            }
        }
        activeIndex = answered.indexOfFirst { !it }.takeIf { it >= 0 } ?: 0
    }

    /** What each field holds, in template order. */
    val answers: List<String> get() = typed.toList()

    /**
     * Whether every field has an answer.
     *
     * An empty answer is legal -- the spec's empty alternative means "leave this out", and the same
     * goes for an `{input:}` the user wants blank -- so this is not a gate on Done. It is what the
     * strip reads to know whether Done is the natural next step, and what the controller reads to
     * know a form has nothing to ask.
     */
    val isComplete: Boolean get() = answered.all { it }

    /** Appends to the active field. Ignored on a choice field, whose answer comes from its chips. */
    fun type(text: String) {
        val field = fields.getOrNull(activeIndex) ?: return
        if (field.kind != FormField.Kind.INPUT) return
        typed[activeIndex] += text
        answered[activeIndex] = typed[activeIndex].isNotEmpty()
    }

    /**
     * Removes the last character of the active field.
     *
     * @return whether there was anything to remove. The controller consumes the keystroke either
     * way: a backspace while a form is open must never reach the user's real text.
     */
    fun backspace(): Boolean {
        val field = fields.getOrNull(activeIndex) ?: return false
        if (field.kind != FormField.Kind.INPUT || typed[activeIndex].isEmpty()) return false
        typed[activeIndex] = typed[activeIndex].dropLast(1)
        answered[activeIndex] = typed[activeIndex].isNotEmpty()
        return true
    }

    /** Answers the active choice field with its option [index]. Does not advance; the strip does. */
    fun choose(index: Int) {
        val field = fields.getOrNull(activeIndex) ?: return
        if (field.kind != FormField.Kind.CHOICE) return
        val choice = field.choices.getOrNull(index) ?: return
        typed[activeIndex] = choice
        answered[activeIndex] = true
    }

    fun next() {
        if (activeIndex < fields.size - 1) activeIndex++
    }

    fun previous() {
        if (activeIndex > 0) activeIndex--
    }

    /**
     * The template with every field's span replaced by its answer.
     *
     * Back to front, so replacing an earlier span cannot move the spans that follow it. Every other
     * placeholder is left exactly as written -- `{cursor}`, `{date}` and the rest belong to
     * `resolvePlaceholders`, which runs on this result afterwards.
     */
    fun resolved(): String {
        val out = StringBuilder(template)
        for (i in fields.indices.reversed()) {
            out.replace(fields[i].start, fields[i].end, typed[i])
        }
        return out.toString()
    }
}
