// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.expander

import kotlinx.serialization.Serializable

/**
 * When a snippet's [Snippet.trigger] turns into its expansion.
 *
 * [ON_DELIMITER] is what every snippet did before trigger modes existed, and is the default, so a
 * snippet stored by an older build reads back behaving exactly as it did.
 *
 * [IMMEDIATE] fires the moment the trigger is complete, with no delimiter — the spec recommends it
 * with a prefix like `;`. It cannot be used for a trigger another trigger starts with, or for one
 * ending in a space or punctuation, because neither could ever fire; see
 * [ExpanderEngine.immediateRefusalFor], which is what the snippet editor refuses on.
 */
@Serializable
enum class TriggerMode { ON_DELIMITER, IMMEDIATE }

/**
 * A single text-expansion snippet: typing [trigger] replaces it with [expansion], after
 * placeholder resolution (see [resolvePlaceholders]), either when a delimiter follows or as soon
 * as the trigger is complete, per [mode].
 *
 * Triggers are matched case-insensitively, and the case the user typed carries into the
 * expansion — see [ExpanderEngine.applyCase].
 */
@Serializable
data class Snippet(
    val trigger: String,
    val expansion: String,
    val mode: TriggerMode = TriggerMode.ON_DELIMITER,
    /**
     * What to call it in the panel, or empty for none.
     *
     * Shown beside the trigger, never instead of it: the trigger is what has to be typed, and hiding
     * it behind a friendly label would make the panel useless for learning one's own snippets.
     */
    val name: String = "",
    /** The group it is filed under in the panel, or empty for none. */
    val folder: String = "",
    /**
     * The packages this snippet keeps to, or empty for every app. See [SnippetApps].
     */
    val apps: Set<String> = emptySet(),
) {
    /** Whether [query] finds this snippet: by anything the user wrote into it and sees in a list. */
    fun matches(query: String): Boolean =
        listOf(trigger, expansion, name, folder).any { it.contains(query, ignoreCase = true) }
}
