// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.expander

/** Result of a successful trigger match: the already placeholder-resolved text to insert in
 *  place of the trigger, and how many characters before the end of that text the cursor should
 *  land afterwards (null = leave the cursor at the end, the normal case). */
data class Expansion(val text: String, val cursorOffsetFromEnd: Int?)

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
