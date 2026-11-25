// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.expander

import kotlinx.serialization.Serializable

/**
 * A single text-expansion snippet: typing [trigger] followed by a delimiter (space or
 * punctuation) replaces it with [expansion], after placeholder resolution (see
 * [resolvePlaceholders]).
 *
 * This is the whole data model for v1 of the text expander. Deliberately simple: one trigger
 * mode (expand on delimiter), no per-snippet options. See the project's spec doc for the fuller
 * feature set (immediate-trigger mode, suggestion-chip mode, {input:...}/{choice:...}
 * placeholders, espanso import) planned for later iterations.
 */
@Serializable
data class Snippet(
    val trigger: String,
    val expansion: String,
)
