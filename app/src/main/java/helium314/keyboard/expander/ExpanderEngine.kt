// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.expander

/** Result of a successful trigger match: the already placeholder-resolved text to insert in
 *  place of the trigger, and how many characters before the end of that text the cursor should
 *  land afterwards (null = leave the cursor at the end, the normal case). */
data class Expansion(val text: String, val cursorOffsetFromEnd: Int?)

/** Pure matching logic, kept separate from [TextExpanderController] so it can be tested without
 *  any Android input-connection machinery involved. */
object ExpanderEngine {
    /**
     * [textBeforeSeparator] is the text immediately before the separator the user just typed
     * (e.g. typing "...hi btw " means this is "...hi btw"). [resolve] turns a snippet's raw
     * expansion template into final text (placeholder resolution needs a Context, which this
     * object otherwise has no reason to know about).
     *
     * Returns the resolved [Expansion] together with how many trailing characters of
     * [textBeforeSeparator] it should replace (i.e. the matched trigger's length), or null if no
     * snippet's trigger matches.
     */
    fun match(
        textBeforeSeparator: CharSequence,
        snippets: List<Snippet>,
        resolve: (String) -> String
    ): Pair<Expansion, Int>? {
        if (textBeforeSeparator.isEmpty() || snippets.isEmpty()) return null
        // Prefer the longest matching trigger so e.g. ":d" and ":date" can coexist sensibly.
        val match = snippets
            .filter { it.trigger.isNotEmpty() && endsWithTriggerAtWordBoundary(textBeforeSeparator, it.trigger) }
            .maxByOrNull { it.trigger.length }
            ?: return null

        val resolved = resolve(match.expansion)
        val cursorIndex = resolved.indexOf(CURSOR_MARKER)
        val finalText = if (cursorIndex < 0) resolved else resolved.replace(CURSOR_MARKER, "")
        val offsetFromEnd = if (cursorIndex < 0) null else finalText.length - cursorIndex
        return Expansion(finalText, offsetFromEnd) to match.trigger.length
    }

    private fun endsWithTriggerAtWordBoundary(text: CharSequence, trigger: String): Boolean {
        if (!text.endsWith(trigger)) return false
        val boundaryIndex = text.length - trigger.length - 1
        if (boundaryIndex < 0) return true // trigger sits right at the start of the field
        return !text[boundaryIndex].isLetterOrDigit()
    }
}
