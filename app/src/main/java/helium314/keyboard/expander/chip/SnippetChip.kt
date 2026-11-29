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

    /** What the chip reads: the trigger and what it would insert, on one line. */
    fun labelFor(snippet: Snippet, resolve: (String) -> String): String =
        snippet.trigger + SEPARATOR + SnippetPanel.previewOf(resolve(snippet.expansion))
}
