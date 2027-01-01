// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.expander.form

/**
 * The text a finished form wants inserted, and how much of what the user typed it replaces.
 *
 * Not an `ImmediateExpansion`: building one needs `{cursor}` resolved, which needs a `Context`, and
 * this package stays free of Android types. The call site runs [template] through
 * `resolvePlaceholders` and builds the expansion there, so the one path by which a snippet reaches
 * the field is reused rather than copied.
 */
data class FormResult(
    val template: String,
    val composingToReplace: Int,
    val committedToReplace: Int,
    /**
     * The text that was in front of the cursor when the form opened, and that the insertion
     * replaces: the abbreviation, with its separator on the delimiter path.
     *
     * Checked again at Done. The counts above were computed when the form opened and nothing stops
     * the field from changing while it is open, so without this the insertion would delete that
     * many characters wherever the cursor happens to be by then -- the user's own text.
     */
    val replacedText: String,
    /** The trigger as the user typed it, for the case rule. */
    val typedTrigger: String,
    /** The trigger as the snippet stores it, the other half of the case rule. */
    val storedTrigger: String,
    val shiftWasPressed: Boolean,
    /** Answers to the fields that say `last`, by label, to remember once the text is in the field. */
    val lastValues: Map<String, String> = emptyMap(),
)

/**
 * What the form has to remember about the expansion that opened it.
 *
 * [replacedText] is what sat in front of the cursor then, and what the insertion replaces -- the
 * abbreviation, with its separator on the delimiter path. [typedTrigger] is the abbreviation
 * without that separator: the usage count is kept under it, and it is half of the case rule, whose
 * other half is [storedTrigger], the trigger as the snippet stores it.
 */
data class FormTrigger(
    val replacedText: String,
    val typedTrigger: String,
    val storedTrigger: String,
    val shiftWasPressed: Boolean,
)

/**
 * The one object the keyboard talks to about an open snippet form.
 *
 * An object rather than a field on `LatinIME` so that the hook in `InputLogic.onCodeInput` is a
 * question and not a design: a merge with upstream sees one call, and everything it decides lives
 * here. The same reason `expander/` keeps the rest of its logic out of upstream's files.
 *
 * `@Volatile` because the settings UI, the spell checker and the IME share one process -- the
 * manifest declares no `android:process`, as `SuggestionOverride` records for the same reason -- so
 * this field is reachable from more than one thread even though only the IME ever writes it.
 */
object SnippetFormController {

    @Volatile private var form: SnippetForm? = null
    @Volatile private var composingToReplace: Int = 0
    @Volatile private var committedToReplace: Int = 0
    @Volatile private var trigger: FormTrigger = FormTrigger("", "", "", false)

    /** Called after anything changes the form, so the strip can redraw. Set by the strip. */
    var onChanged: (() -> Unit)? = null

    @JvmStatic fun isOpen(): Boolean = form != null

    /** The open form, for the strip to draw and to answer; null when none is open. */
    @JvmStatic fun current(): SnippetForm? = form

    /**
     * Opens a form for [template], if it has anything to ask.
     *
     * @return false when the template has no fields, or when every field answers itself (a
     * single-option `{choice:}`), in which case the caller expands it the ordinary way. The two
     * replace counts are kept as given and handed back by [finish]: the expansion is applied as one
     * edit on Done, so a single backspace reverts it exactly as it reverts any other expansion.
     * [last] is what was remembered for this snippet, by label.
     */
    @JvmStatic
    fun open(
        template: String,
        composingToReplace: Int,
        committedToReplace: Int,
        trigger: FormTrigger,
        last: Map<String, String> = emptyMap(),
    ): Boolean {
        val fields = SnippetFormParser.fields(template)
        if (fields.isEmpty()) return false
        val candidate = SnippetForm(template, fields, last)
        if (!candidate.asksSomething) return false
        form = candidate
        this.composingToReplace = composingToReplace
        this.committedToReplace = committedToReplace
        this.trigger = trigger
        onChanged?.invoke()
        return true
    }

    /**
     * Offers a typed character to the form.
     *
     * @return whether the form took it. False when no form is open, so the keystroke follows its
     * ordinary path.
     */
    @JvmStatic
    fun onCodePoint(codePoint: Int): Boolean {
        val open = form ?: return false
        open.type(String(Character.toChars(codePoint)))
        onChanged?.invoke()
        return true
    }

    /**
     * The answer being typed, or null when no form is open. Capitals go by it: the field does not
     * change while the form is open, so going by the field would ask for them all along.
     */
    @JvmStatic
    fun answerBeingTyped(): String? = form?.let {
        // a filled-in answer is replaced by the next letter
        if (it.isPrefilled) "" else it.answers.getOrElse(it.activeIndex) { "" }
    }

    /**
     * Offers a backspace to the form.
     *
     * @return whether the form took it, which is true whenever one is open even if the active field
     * was already empty: a backspace while a form is open must never cost the user a character of
     * their real text.
     */
    @JvmStatic
    fun onBackspace(): Boolean {
        val open = form ?: return false
        open.backspace()
        onChanged?.invoke()
        return true
    }

    /** Answers the active choice field and moves on. */
    @JvmStatic
    fun choose(index: Int) {
        val open = form ?: return
        open.choose(index)
        open.next()
        onChanged?.invoke()
    }

    /** Keeps the filled-in value of the active field, for a tap on it. */
    @JvmStatic
    fun keep() {
        form?.keep()
        onChanged?.invoke()
    }

    @JvmStatic
    fun next() {
        form?.next()
        onChanged?.invoke()
    }

    @JvmStatic
    fun previous() {
        form?.previous()
        onChanged?.invoke()
    }

    /**
     * Offers committed text -- an emoji, or any key that types more than one character -- to the
     * form. It arrives through `onTextInput` rather than `onCodeInput`, so it needs its own door.
     */
    @JvmStatic
    fun onText(text: String): Boolean {
        val open = form ?: return false
        open.type(text)
        onChanged?.invoke()
        return true
    }

    /** Throws the form away. Nothing is inserted and the abbreviation is left as the user typed it. */
    @JvmStatic
    fun cancel() {
        form = null
        // Dropped with the form: the strip that set it is on its way out, and a callback left here
        // holds on to a view, and through it to a LatinIME, that is no longer anyone's.
        onChanged?.invoke()
        onChanged = null
    }

    /**
     * Closes the form and reports what to insert, or null when none is open or when a sum still
     * needs a number, in which case the form stays open and says so.
     *
     * Closing is part of finishing, so a second Done cannot insert the text twice.
     */
    @JvmStatic
    fun finish(): FormResult? {
        val open = form ?: return null
        // A sum needs a number that is not there: the form stays, on the field in question.
        if (open.askForNumber()) {
            onChanged?.invoke()
            return null
        }
        val result = FormResult(
            template = open.resolved(),
            composingToReplace = composingToReplace,
            committedToReplace = committedToReplace,
            replacedText = trigger.replacedText,
            typedTrigger = trigger.typedTrigger,
            storedTrigger = trigger.storedTrigger,
            shiftWasPressed = trigger.shiftWasPressed,
            lastValues = open.toRemember,
        )
        form = null
        onChanged?.invoke()
        onChanged = null
        return result
    }

    /**
     * The keyboard closed or the field changed: forget everything and insert nothing.
     *
     * The same answer as Cancel, and the only safe one -- a form restored into a different field
     * would insert text where it was never asked for.
     */
    @JvmStatic
    fun dropOnFinishInput() = cancel()
}
