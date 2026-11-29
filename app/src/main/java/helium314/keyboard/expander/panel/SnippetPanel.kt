// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.expander.panel

import helium314.keyboard.expander.CURSOR_MARKER
import helium314.keyboard.expander.ExpanderEngine
import helium314.keyboard.expander.ImmediateExpansion
import helium314.keyboard.expander.Snippet

/** One row of the snippets panel: the snippet itself, and the single line of text shown under
 *  its trigger. */
data class PanelRow(val snippet: Snippet, val preview: String)

/**
 * Every decision the snippets panel makes, with no Android in sight.
 *
 * The panel is a view, and this project has no way to test a view, so the view is left with
 * nothing to decide: it asks this object which rows to show and what a tap replaces, and draws
 * the answer. [insertionFor] returns the same [ImmediateExpansion] type the immediate-trigger
 * path uses, which is what lets `InputLogic` perform a tap through exactly the code that
 * performs a typed trigger.
 */
object SnippetPanel {
    /** A preview is one line in a list, not the expansion itself. */
    const val PREVIEW_MAX_CHARS = 80

    /** Longer than any abbreviation anyone types; past this it is a URL or a paste, not a query. */
    const val QUERY_MAX_CHARS = 32

    private val WHITESPACE = Regex("""\s+""")

    /**
     * What the user has already typed, used both to narrow the list and as what a tap replaces.
     *
     * The word before the cursor is where the query already is — there is no search box, because
     * a text field inside the keyboard cannot be typed into without the keyboard it replaced.
     */
    fun query(textBeforeCursor: CharSequence): String {
        // An abbreviation being typed ends in a letter or a digit. Anything else means there is
        // no abbreviation in progress, and taking the run anyway would make a tap delete the word
        // and punctuation the user had just finished: "ahoj." became the query, and inserting
        // replaced it.
        if (textBeforeCursor.lastOrNull()?.isLetterOrDigit() != true) return ""
        return textBeforeCursor.takeLastWhile { !it.isWhitespace() }
            .takeLast(QUERY_MAX_CHARS)
            .toString()
    }

    /** The snippets to list for [query], in the order given, each with its preview resolved. */
    fun rows(snippets: List<Snippet>, query: String, resolve: (String) -> String): List<PanelRow> =
        snippets
            .filter {
                query.isEmpty() ||
                    it.trigger.contains(query, ignoreCase = true) ||
                    it.expansion.contains(query, ignoreCase = true)
            }
            .map { PanelRow(it, previewOf(resolve(it.expansion))) }

    /** One line of what a snippet inserts. Shared with the suggestion chip, which shows the same
     *  thing in a narrower place. */
    internal fun previewOf(resolved: String): String = resolved
        .replace(CURSOR_MARKER, "")
        .replace(WHITESPACE, " ")
        .trim()
        .take(PREVIEW_MAX_CHARS)

    /**
     * What tapping [snippet] inserts, and how much of what was typed it takes back out.
     *
     * [composingLength] is what `WordComposer` holds, so the caller knows which part of the query
     * is live composing text and which is already committed — the same split the immediate path
     * makes, and for the same reason.
     */
    fun insertionFor(
        snippet: Snippet,
        query: String,
        composingLength: Int,
        resolve: (String) -> String,
    ): ImmediateExpansion {
        val expansion = ExpanderEngine.expansionOf(resolve(snippet.expansion))
        val composing = minOf(query.length, composingLength)
        return ImmediateExpansion(
            text = expansion.text,
            cursorOffsetFromEnd = expansion.cursorOffsetFromEnd,
            composingToReplace = composing,
            committedToReplace = query.length - composing,
        )
    }
}
