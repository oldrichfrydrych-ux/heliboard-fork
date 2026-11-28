// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.expander

import android.content.Context
import helium314.keyboard.latin.RichInputConnection
import helium314.keyboard.latin.utils.Log

/**
 * Single entry point called from [helium314.keyboard.latin.inputlogic.InputLogic] right after a
 * separator (space or punctuation) has been committed to the text field. This is the only place
 * where the text expander touches HeliBoard's own input handling - everything else about the
 * feature (storage, matching, placeholders, settings UI) lives in this package, per CLAUDE.md's
 * "new features live in their own files/modules" rule.
 *
 * Deliberately defensive: any failure here is swallowed (after logging) rather than risking the
 * user's actual typing, since this runs on every single separator keystroke.
 */
object TextExpanderController {
    private const val TAG = "TextExpanderController"

    // Generous but bounded; snippet triggers are expected to be short (a few characters to a
    // couple of words), so there's no reason to scan further back than this.
    private const val MAX_LOOKBACK = 100

    @JvmStatic
    fun onSeparatorCommitted(connection: RichInputConnection, context: Context) {
        try {
            tryExpand(connection, context)
        } catch (e: Exception) {
            Log.e(TAG, "text expansion failed, skipping", e)
        }
    }

    private fun tryExpand(connection: RichInputConnection, context: Context) {
        if (!SnippetStore.isEnabled(context)) return
        val snippets = SnippetStore.getAll(context)
        if (snippets.isEmpty()) return

        // The separator that was just typed is already the last character committed to the field.
        val textWithSeparator = connection.getTextBeforeCursor(MAX_LOOKBACK, 0) ?: return
        if (textWithSeparator.isEmpty()) return
        val separator = textWithSeparator.last()
        val textBeforeSeparator = textWithSeparator.subSequence(0, textWithSeparator.length - 1)

        val (expansion, triggerLength) = ExpanderEngine.match(textBeforeSeparator, snippets, false) {
            resolvePlaceholders(it, context)
        } ?: return

        connection.deleteTextBeforeCursor(triggerLength + 1) // the trigger plus the separator
        connection.commitText(expansion.text + separator, 1)

        val offset = expansion.cursorOffsetFromEnd
        if (offset != null && offset > 0) {
            val end = connection.getExpectedSelectionEnd()
            // -1 to land before the separator we just re-inserted.
            val pos = (end - offset - 1).coerceAtLeast(0)
            connection.setSelection(pos, pos)
        }
    }
}
