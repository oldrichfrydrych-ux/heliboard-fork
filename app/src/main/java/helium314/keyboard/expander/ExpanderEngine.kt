// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.expander

/** Result of a successful trigger match: the already placeholder-resolved text to insert in
 *  place of the trigger, and how many characters before the end of that text the cursor should
 *  land afterwards (null = leave the cursor at the end, the normal case). */
data class Expansion(val text: String, val cursorOffsetFromEnd: Int?)

/**
 * An expansion that fires mid-word, with the trigger split the way the text field holds it.
 *
 * A typed letter is live *composing* text while its word is being written, but punctuation is
 * committed, so a trigger like `;dk` spans one committed character and two composing ones. The
 * caller has to discard those two differently — committed text is deleted, composing text is
 * dropped — which is why one length is not enough. Their sum is the trigger's length.
 */
data class ImmediateExpansion(
    val text: String,
    val cursorOffsetFromEnd: Int?,
    val composingToReplace: Int,
    val committedToReplace: Int,
)

/**
 * The expansion that just happened, kept so the next backspace can undo it.
 *
 * [inserted] is everything the expansion put into the field — for a delimiter expansion that
 * includes the separator, because that is what was inserted — and [trigger] is what comes back,
 * with the same separator, so reverting `;dk ` leaves `;dk `. [cursorWithin] is where the cursor
 * was left inside [inserted], which is its length unless the snippet used `{cursor}`.
 */
data class LastExpansion(
    val trigger: String,
    val inserted: String,
    val cursorWithin: Int,
    val cursorEnd: Int,
)

/**
 * How to undo an expansion: [replaced] is the text to take back out, [insert] what goes in its
 * place.
 *
 * [replaced] may span the cursor, which is what happens whenever the snippet used `{cursor}`;
 * `RichInputConnection.replaceTextAtCursor` already handles that case, so this says what to
 * replace rather than how many characters lie on each side.
 */
data class Revert(val replaced: String, val insert: String, val afterCursor: Int)

/** Why a trigger could never fire immediately. Both cases are refused where the user chooses the
 *  mode, because both would otherwise look like the feature simply not working. */
enum class ImmediateRefusal {
    /** The trigger ends in a space or punctuation, so it completes on the separator path, which
     *  immediate mode does not run on. */
    ENDS_WITH_SEPARATOR,

    /** Another trigger starts with this one, so the text can never end with this one at the
     *  moment it is complete — one more character and it is no longer at the end. */
    EXTENDED_BY_ANOTHER,
}

/** Pure matching logic, kept separate from [TextExpanderController] so it can be tested without
 *  any Android input-connection machinery involved. Nothing here reads a `Context`, an input
 *  connection or the word composer, which is what makes every rule below testable. */
object ExpanderEngine {
    /**
     * [textBeforeSeparator] is the text immediately before the separator the user just typed
     * (e.g. typing "...hi btw " means this is "...hi btw"). [resolve] turns a snippet's raw
     * expansion template into final text (placeholder resolution needs a Context, which this
     * object otherwise has no reason to know about). [shiftWasPressed] says whether the user held
     * shift for the capital in the trigger, as opposed to auto-capitalisation producing it; see
     * [applyCase].
     *
     * Only [TriggerMode.ON_DELIMITER] snippets are considered — an immediate snippet has already
     * had its chance by the time a separator arrives, and firing it here would expand it twice.
     *
     * Returns the resolved [Expansion] together with how many trailing characters of
     * [textBeforeSeparator] it should replace (i.e. the matched trigger's length), or null if no
     * snippet's trigger matches.
     */
    fun match(
        textBeforeSeparator: CharSequence,
        snippets: List<Snippet>,
        shiftWasPressed: Boolean,
        resolve: (String) -> String
    ): Pair<Expansion, Int>? {
        if (textBeforeSeparator.isEmpty() || snippets.isEmpty()) return null
        // Prefer the longest matching trigger so e.g. ":d" and ":date" can coexist sensibly.
        val match = snippets
            .filter {
                it.mode == TriggerMode.ON_DELIMITER && it.trigger.isNotEmpty() &&
                    endsWithTriggerAtWordBoundary(textBeforeSeparator, it.trigger)
            }
            .maxByOrNull { it.trigger.length }
            ?: return null

        val typed = textBeforeSeparator.takeLast(match.trigger.length).toString()
        val resolved = applyCase(typed, match.trigger, resolve(match.expansion), shiftWasPressed)
        return expansionOf(resolved) to match.trigger.length
    }

    /**
     * The expansion for a trigger that has just become complete, or null.
     *
     * [textBeforeCursor] is everything before the cursor, committed text and the composing word
     * together; [composingLength] says how much of its tail is composing. Only
     * [TriggerMode.IMMEDIATE] snippets are considered, and a trigger that another trigger extends
     * is suppressed — see [ImmediateRefusal.EXTENDED_BY_ANOTHER] for why that is permanent rather
     * than a delay.
     */
    fun immediateMatch(
        textBeforeCursor: CharSequence,
        composingLength: Int,
        snippets: List<Snippet>,
        shiftWasPressed: Boolean,
        resolve: (String) -> String,
    ): ImmediateExpansion? {
        if (textBeforeCursor.isEmpty() || snippets.isEmpty()) return null
        val match = snippets
            .filter {
                it.mode == TriggerMode.IMMEDIATE && it.trigger.isNotEmpty() &&
                    endsWithTriggerAtWordBoundary(textBeforeCursor, it.trigger) &&
                    !isExtendedByAnother(it.trigger, snippets)
            }
            .maxByOrNull { it.trigger.length }
            ?: return null

        val length = match.trigger.length
        val typed = textBeforeCursor.takeLast(length).toString()
        val resolved = applyCase(typed, match.trigger, resolve(match.expansion), shiftWasPressed)
        val expansion = expansionOf(resolved)
        val composing = minOf(length, composingLength)
        return ImmediateExpansion(
            text = expansion.text,
            cursorOffsetFromEnd = expansion.cursorOffsetFromEnd,
            composingToReplace = composing,
            committedToReplace = length - composing,
        )
    }

    /**
     * Why [trigger] could not be an immediate trigger alongside [others], or null if it could.
     *
     * This is the save-time half of the extension rule. At runtime an extended trigger simply
     * does not fire, which is the safe failure; but setting one and watching it do nothing for
     * ever, with no explanation, is the "a trigger that can never be typed" problem the rule
     * exists to prevent. So the editor refuses it at the moment the user creates it.
     *
     * [others] should not contain the snippet being edited — a trigger does not extend itself,
     * but an identical trigger in the list would be reported as a collision rather than ignored.
     */
    fun immediateRefusalFor(trigger: String, others: List<Snippet>): ImmediateRefusal? {
        val last = trigger.lastOrNull() ?: return null
        if (!last.isLetterOrDigit()) return ImmediateRefusal.ENDS_WITH_SEPARATOR
        if (isExtendedByAnother(trigger, others)) return ImmediateRefusal.EXTENDED_BY_ANOTHER
        return null
    }

    /**
     * The snippet in [others] that already holds [trigger], ignoring case, or null if none does.
     *
     * [SnippetStore.upsert] replaces on a collision rather than keeping both, which is right —
     * two snippets sharing a trigger would leave one of them unreachable — but it means saving a
     * trigger someone else holds deletes that someone. The editor asks this first and refuses, so
     * the replacement is never something the user walks into without being told.
     *
     * [others] must not contain the snippet being edited, or editing a snippet's expansion would
     * report the snippet colliding with itself and could never be saved.
     */
    fun duplicateTriggerIn(trigger: String, others: List<Snippet>): Snippet? =
        others.firstOrNull { it.trigger.equals(trigger, ignoreCase = true) }

    /** Whether any snippet's trigger is strictly longer than [trigger] and starts with it. The
     *  other snippet's own mode is deliberately not considered: a trigger the user could never
     *  reach is no better for being on the delimiter path. */
    private fun isExtendedByAnother(trigger: String, snippets: List<Snippet>): Boolean =
        snippets.any {
            it.trigger.length > trigger.length && it.trigger.startsWith(trigger, ignoreCase = true)
        }

    /**
     * Carries the case the user typed into the expansion.
     *
     * The spec's rule is "case follows the abbreviation: `;Adr` gives a capitalised expansion",
     * which means triggers have to match case-insensitively — so this decides what the difference
     * between what was typed and what was stored was *meant* to say.
     *
     * [shiftWasPressed] gates the leading capital because auto-capitalisation at the start of a
     * sentence produces exactly the same characters as a deliberate capital. Without it, `;adr`
     * typed where auto-caps is active would silently give a capitalised expansion, which for
     * snippets that already existed is a change in behaviour nobody asked for.
     */
    fun applyCase(
        typedTrigger: String,
        storedTrigger: String,
        expansion: String,
        shiftWasPressed: Boolean,
    ): String {
        if (typedTrigger == storedTrigger) return expansion
        val cased = typedTrigger.filter { it.isLetter() }
        if (cased.length > 1 && cased.all { it.isUpperCase() }) return expansion.uppercase()
        val firstCased = typedTrigger.indexOfFirst { it.isLetter() }
        if (shiftWasPressed && firstCased >= 0 && typedTrigger[firstCased].isUpperCase() &&
            typedTrigger.substring(firstCased + 1) == storedTrigger.substring(firstCased + 1)
        ) {
            return expansion.replaceFirstChar { it.uppercaseChar() }
        }
        return expansion
    }

    /**
     * How to undo [record], or null if the text no longer shows what it describes.
     *
     * Both sides of the cursor are checked, because a snippet using `{cursor}` deliberately
     * leaves the cursor inside the inserted text — checking only what precedes it would make
     * revert quietly impossible for exactly the snippets most worth reverting.
     */
    fun revertFor(
        record: LastExpansion?,
        cursorEnd: Int,
        textBeforeCursor: CharSequence,
        textAfterCursor: () -> CharSequence,
    ): Revert? {
        if (record == null) return null
        // The record describes one place in one text field. A cursor that is no longer there
        // means whatever sits in front of it belongs to something else, however much it may
        // look like the expansion — another field, or the same field after the user tapped
        // somewhere and tapped back.
        if (record.cursorEnd != cursorEnd) return null
        val before = record.inserted.take(record.cursorWithin)
        if (!textBeforeCursor.endsWith(before)) return null
        val after = record.inserted.drop(record.cursorWithin)
        // Reading what follows the cursor costs an IPC — it is the one thing on this path that
        // is not served from a cache — so it is read only when the record reaches past the
        // cursor, which only a `{cursor}` snippet does.
        if (after.isNotEmpty() && !textAfterCursor().startsWith(after)) return null
        return Revert(record.inserted, record.trigger, after.length)
    }

    /** Splits the cursor marker out of resolved text into an offset from the end. */
    internal fun expansionOf(resolved: String): Expansion {
        val cursorIndex = resolved.indexOf(CURSOR_MARKER)
        val finalText = if (cursorIndex < 0) resolved else resolved.replace(CURSOR_MARKER, "")
        return Expansion(finalText, if (cursorIndex < 0) null else finalText.length - cursorIndex)
    }

    private fun endsWithTriggerAtWordBoundary(text: CharSequence, trigger: String): Boolean {
        if (!text.endsWith(trigger, ignoreCase = true)) return false
        val boundaryIndex = text.length - trigger.length - 1
        if (boundaryIndex < 0) return true // trigger sits right at the start of the field
        return !text[boundaryIndex].isLetterOrDigit()
    }
}
