// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.expander

import android.content.Context
import helium314.keyboard.latin.RichInputConnection
import helium314.keyboard.latin.utils.InputTypeUtils
import helium314.keyboard.latin.utils.Log

/**
 * Where the text expander meets HeliBoard's own input handling, and the only place it does —
 * everything else about the feature (storage, matching, placeholders, settings UI) lives in this
 * package, per CLAUDE.md's "new features live in their own files/modules" rule.
 *
 * The split matters for immediate mode. A typed letter is live *composing* text, held by
 * `WordComposer`, and rewriting it from out here would leave the composer holding the trigger for
 * the next separator to re-commit after the expansion. The composer is package-private to
 * `InputLogic` and cannot be reset from here, so this object only ever *decides*: it answers what
 * should be expanded and what the expansion replaces, and `InputLogic` performs it. That keeps
 * every rule testable and keeps the expander away from the personal dictionary, which upstream's
 * own reset and revert paths write to.
 *
 * Deliberately defensive: any failure here is swallowed (after logging) rather than risking the
 * user's actual typing, since this now runs on every single keystroke.
 */
object TextExpanderController {
    private const val TAG = "TextExpanderController"

    // Generous but bounded; snippet triggers are expected to be short (a few characters to a
    // couple of words), so there's no reason to scan further back than this.
    private const val MAX_LOOKBACK = 100

    /**
     * Called right after a separator has been committed, for [TriggerMode.ON_DELIMITER] snippets.
     * This path still performs its own expansion: the separator is committed text and the
     * composing word has already been resolved by the time it runs.
     */
    @JvmStatic
    fun onSeparatorCommitted(
        connection: RichInputConnection,
        context: Context,
        shiftWasPressed: Boolean,
        inputType: Int,
    ) {
        try {
            tryExpand(connection, context, shiftWasPressed, inputType)
        } catch (e: Exception) {
            Log.e(TAG, "text expansion failed, skipping", e)
        }
    }

    /**
     * The expansion to apply now, or null if there is nothing to do.
     *
     * [composingWord] is what `WordComposer` currently holds — empty when suggestions are off and
     * characters are committed directly — and its length is what tells the caller how much of the
     * trigger is composing rather than committed text.
     *
     * Returning a value does **not** change anything: the caller discards the composing text,
     * deletes the committed part of the trigger and commits the expansion, because only it can
     * reset the composer.
     */
    @JvmStatic
    fun immediateExpansion(
        connection: RichInputConnection,
        composingWord: String,
        shiftWasPressed: Boolean,
        context: Context,
        inputType: Int,
    ): ImmediateExpansion? = try {
        findImmediate(connection, composingWord, shiftWasPressed, context, inputType)
    } catch (e: Exception) {
        Log.e(TAG, "immediate expansion failed, skipping", e)
        null
    }

    private fun findImmediate(
        connection: RichInputConnection,
        composingWord: String,
        shiftWasPressed: Boolean,
        context: Context,
        inputType: Int,
    ): ImmediateExpansion? {
        if (!SnippetStore.isEnabled(context) || isPasswordField(inputType)) return null
        // Served from RichInputConnection's own cache at this length, so this is not an IPC.
        val text = connection.getTextBeforeCursor(MAX_LOOKBACK, 0)
        if (text.isNullOrEmpty()) return null
        // The gate: an immediate trigger can only complete on its own last character, and a
        // trigger ending in a separator is refused where the mode is chosen. So a keystroke whose
        // character is not one of those cannot start an expansion, and costs nothing further.
        if (text.last() !in SnippetStore.immediateLastChars(context)) return null
        return ExpanderEngine.immediateMatch(
            text, composingWord.length, SnippetStore.getAll(context), shiftWasPressed
        ) { resolvePlaceholders(it, context) }
    }

    /** A password box is not a place to paste a stored snippet. The spec only forbids *learning*
     *  in these fields, but this is the same class of mistake. */
    private fun isPasswordField(inputType: Int): Boolean =
        InputTypeUtils.isPasswordInputType(inputType) || InputTypeUtils.isVisiblePasswordInputType(inputType)

    private fun tryExpand(
        connection: RichInputConnection,
        context: Context,
        shiftWasPressed: Boolean,
        inputType: Int,
    ) {
        if (!SnippetStore.isEnabled(context) || isPasswordField(inputType)) return
        val snippets = SnippetStore.getAll(context)
        if (snippets.isEmpty()) return

        // The separator that was just typed is already the last character committed to the field.
        val textWithSeparator = connection.getTextBeforeCursor(MAX_LOOKBACK, 0) ?: return
        if (textWithSeparator.isEmpty()) return
        val separator = textWithSeparator.last()
        val textBeforeSeparator = textWithSeparator.subSequence(0, textWithSeparator.length - 1)

        val (expansion, triggerLength) =
            ExpanderEngine.match(textBeforeSeparator, snippets, shiftWasPressed) {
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
