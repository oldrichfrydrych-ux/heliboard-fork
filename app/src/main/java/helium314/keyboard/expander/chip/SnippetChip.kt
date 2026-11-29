// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.expander.chip

import helium314.keyboard.expander.Snippet
import helium314.keyboard.expander.TriggerMode
import helium314.keyboard.expander.panel.SnippetPanel

/**
 * Which snippet the suggestion strip offers while a trigger is being typed.
 *
 * A chip is a **completion**: it answers "you have started typing a trigger, here is the one you
 * mean". That is why this matches a prefix where the panel's filter matches anywhere — the panel
 * is a list you are browsing, and this is a guess at what your next few keystrokes would be.
 *
 * Pure, like every other decision in this feature, so the view has nothing to decide and the
 * rules are tested without a keyboard.
 */
object SnippetChip {
    /** Between the trigger and what it inserts. */
    const val SEPARATOR = " → "

    /**
     * The snippet to offer for [query], or null if there is nothing worth offering.
     *
     * The shortest matching trigger wins, because it is the one the user is closest to finishing;
     * ties go to the first in the list, which the store keeps in alphabetical order.
     */
    fun match(query: String, snippets: List<Snippet>): Snippet? {
        if (query.isEmpty()) return null
        return snippets
            .filter { it.trigger.startsWith(query, ignoreCase = true) }
            // An immediate trigger typed in full is about to expand by itself; offering it would
            // be a chip for something that is already happening.
            .filterNot { it.mode == TriggerMode.IMMEDIATE && it.trigger.equals(query, ignoreCase = true) }
            .minByOrNull { it.trigger.length }
    }

    /**
     * The snippet to offer **while a word is being typed**, where showing a chip costs the strip
     * its dictionary suggestions.
     *
     * [match] alone is not enough there. The strip is never empty while a word is composing —
     * `Suggest` puts the typed word in the list unconditionally — so a chip offered only on the
     * empty-strip path is a chip that never appears. Offering it on the path that does run means
     * replacing suggestions, and that is only free when the query carries punctuation, which no
     * dictionary has candidates for anyway. A plain word keeps its suggestions, which is the
     * spec's own reason for recommending a `;` prefix on triggers.
     */
    fun matchWhileTyping(query: String, snippets: List<Snippet>): Snippet? {
        if (query.all { it.isLetterOrDigit() }) return null
        return match(query, snippets)
    }

    /**
     * Whether [snippet] is still the one to offer for [query] — asked again when the chip is
     * tapped, rather than trusting what it captured when it was built.
     *
     * In a field where the suggestion strip is not updated, a chip can outlive the text it was
     * built for; a tap then deletes whatever is in front of the cursor now. One question at the
     * only moment that matters covers every way that can happen.
     */
    fun stillOffers(snippet: Snippet, query: String, snippets: List<Snippet>): Boolean =
        match(query, snippets) == snippet

    /** What the chip reads: the trigger and what it would insert, on one line. */
    fun labelFor(snippet: Snippet, resolve: (String) -> String): String =
        snippet.trigger + SEPARATOR + SnippetPanel.previewOf(resolve(snippet.expansion))
}
