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
 *
 * [last] is what was remembered for this snippet, by label; only fields that ask for it look.
 */
class SnippetForm(
    val template: String,
    val fields: List<FormField>,
    last: Map<String, String> = emptyMap(),
) {
    private val sums = SnippetFormParser.sums(template)

    /** One per question: every field but the choices that follow another one's answer. */
    private val questions = fields.indices.filter { i -> linkedTo(i).first() == i }

    private val typed = MutableList(fields.size) { "" }
    private val answered = MutableList(fields.size) { false }

    /** Fields whose text behaves as if selected: the next letter replaces it, backspace clears it. */
    private val prefilled = MutableList(fields.size) { false }

    private var numberMissingAt = -1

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
        // After that, so a form that is all filled in still starts on its first field.
        fields.forEachIndexed { i, field ->
            val start = (if (field.last) last[field.label] else null) ?: field.default
            if (!start.isNullOrEmpty()) {
                typed[i] = start
                answered[i] = true
                prefilled[i] = true
            }
        }
    }

    /** What each field holds, in template order. */
    val answers: List<String> get() = typed.toList()

    /**
     * Whether every field has an answer.
     *
     * An empty answer is legal -- the spec's empty alternative means "leave this out", and the same
     * goes for an `{input:}` the user wants blank -- so this is not a gate on Done. It is what the
     * strip reads to know whether Done is the natural next step.
     */
    val isComplete: Boolean get() = answered.all { it }

    /** Whether there is anything to ask. Not [isComplete]: a field that starts filled in is still
     *  shown, or a remembered value would go into the text without anyone having seen it. */
    val asksSomething: Boolean
        get() = fields.any { it.kind == FormField.Kind.INPUT || it.choices.size > 1 }

    val questionCount: Int get() = questions.size

    /** Whether the active field holds a value the user has neither typed nor kept. */
    val isPrefilled: Boolean get() = prefilled.getOrElse(activeIndex) { false }

    /** Whether Done came back to the active field because a sum needs a number in it. */
    val needsNumber: Boolean get() = numberMissingAt == activeIndex

    /**
     * What the active choice offers: for linked choices the forms of all of them, so that a bare
     * ending like "ý" is never the only thing to go by.
     */
    val options: List<String>
        get() {
            val field = fields.getOrNull(activeIndex) ?: return emptyList()
            val linked = linkedTo(activeIndex)
            return field.choices.indices.map { option ->
                linked.map { fields[it].choices[option] }.filter { it.isNotEmpty() }.distinct().joinToString(" · ")
            }
        }

    /** The fields that share the answer of field [index], itself included, in template order. */
    private fun linkedTo(index: Int): List<Int> {
        val group = fields[index].group ?: return listOf(index)
        return fields.indices.filter { fields[it].group == group }
    }

    private fun put(text: String) {
        typed[activeIndex] = text
        answered[activeIndex] = text.isNotEmpty()
        prefilled[activeIndex] = false
        numberMissingAt = -1
    }

    /** Appends to the active field. Ignored on a choice field, whose answer comes from its chips. */
    fun type(text: String) {
        val field = fields.getOrNull(activeIndex) ?: return
        if (field.kind != FormField.Kind.INPUT || text.isEmpty()) return
        put(if (isPrefilled) text else typed[activeIndex] + text)
    }

    /**
     * Removes the last character of the active field, or all of it when it was filled in.
     *
     * @return whether there was anything to remove. The controller consumes the keystroke either
     * way: a backspace while a form is open must never reach the user's real text.
     */
    fun backspace(): Boolean {
        val field = fields.getOrNull(activeIndex) ?: return false
        if (field.kind != FormField.Kind.INPUT || typed[activeIndex].isEmpty()) return false
        put(if (isPrefilled) "" else typed[activeIndex].dropLast(1))
        return true
    }

    /** Keeps the filled-in value of the active field, so that typing adds to it. */
    fun keep() {
        if (isPrefilled) prefilled[activeIndex] = false
    }

    /** Answers the active choice field, and every one linked to it, with option [index]. Does not
     *  advance; the strip does. */
    fun choose(index: Int) {
        val field = fields.getOrNull(activeIndex) ?: return
        if (field.kind != FormField.Kind.CHOICE || index !in field.choices.indices) return
        for (i in linkedTo(activeIndex)) {
            typed[i] = fields[i].choices[index]
            answered[i] = true
        }
    }

    fun next() {
        questions.firstOrNull { it > activeIndex }?.let { activeIndex = it }
    }

    fun previous() {
        questions.lastOrNull { it < activeIndex }?.let { activeIndex = it }
    }

    /**
     * Goes to the first field that a sum needs a number in, and says whether there is one.
     *
     * A sum that could not work with any number is not a reason: it stays in the text as written.
     */
    fun askForNumber(): Boolean {
        val label = sums.firstNotNullOfOrNull { (work(it) as? SnippetSum.Result.NotANumber)?.label } ?: return false
        activeIndex = fieldLabelled(label)
        numberMissingAt = activeIndex
        // What is there is wrong as a whole, so the next letter starts over.
        prefilled[activeIndex] = typed[activeIndex].isNotEmpty()
        return true
    }

    private fun fieldLabelled(name: String) =
        fields.indexOfFirst { it.kind == FormField.Kind.INPUT && SnippetFormParser.sameLabel(it.label, name) }

    private fun work(sum: FormSum) = SnippetSum.work(sum.text, sum.decimals) { name ->
        fieldLabelled(name).takeIf { it >= 0 }?.let { typed[it] }
    }

    /** The answers to the fields that ask to be remembered, by label; the first of two alike. */
    val toRemember: Map<String, String>
        get() = fields.indices.reversed().filter { fields[it].last }.associate { fields[it].label to typed[it] }

    /**
     * The template with every field's span replaced by its answer and every sum by its result.
     *
     * Every other placeholder is left exactly as written -- `{cursor}`, `{date}` and the rest
     * belong to `resolvePlaceholders`, which runs on this result afterwards.
     */
    fun resolved(): String = SnippetFormParser.replaced(
        template,
        fields.mapIndexed { i, field -> Triple(field.start, field.end, typed[i]) } +
            sums.mapNotNull { sum ->
                (work(sum) as? SnippetSum.Result.Value)?.let { Triple(sum.start, sum.end, it.text) }
            },
    )
}
