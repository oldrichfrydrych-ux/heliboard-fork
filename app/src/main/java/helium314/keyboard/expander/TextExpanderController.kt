// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.expander

import android.content.Context
import helium314.keyboard.latin.RichInputConnection
import helium314.keyboard.latin.LatinIME
import helium314.keyboard.stats.TypingStats
import helium314.keyboard.expander.panel.SnippetPanel
import helium314.keyboard.latin.utils.InputTypeUtils
import helium314.keyboard.expander.form.FormResult
import helium314.keyboard.expander.form.FormTrigger
import helium314.keyboard.expander.form.LastValues
import helium314.keyboard.expander.form.SnippetFormController
import helium314.keyboard.expander.form.SnippetFormParser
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
 * user's actual typing, since this now runs on every single keystroke. `Throwable`, not
 * `Exception`, because the first real failure was an `ExceptionInInitializerError` — a bad regex
 * in [resolvePlaceholders]' own file — which an `Exception` catch let straight through, and the
 * keyboard vanished mid-sentence. Nothing this feature does is worth that.
 */
object TextExpanderController {
    private const val TAG = "TextExpanderController"

    // Generous but bounded; snippet triggers are expected to be short (a few characters to a
    // couple of words), so there's no reason to scan further back than this.
    private const val MAX_LOOKBACK = 100

    /**
     * The expansion that just happened, for the next backspace to undo.
     *
     * One slot, and cleared by anything that is not an expansion, so a revert can only ever undo
     * the expansion that just happened. Not upstream's `revertCommit`, which does the same job for
     * autocorrect but also calls `unlearnWord` — the expander must leave the personal dictionary
     * alone.
     */
    private var lastExpansion: LastExpansion? = null

    /**
     * @param trigger what was replaced, which is not always the snippet's trigger: the panel path
     *   replaces the query the user had typed, and the separator path replaces the trigger *plus*
     *   the separator. It is the right thing for a revert and the wrong thing to count by.
     * @param used the snippet's own trigger, for [SnippetUsage]. Separate for exactly that reason --
     *   counting by [trigger] would file panel insertions under whatever was half-typed and
     *   separator expansions under `;adr ` rather than `;adr`.
     */
    private fun remember(
        context: Context,
        trigger: String,
        used: String,
        inserted: String,
        cursorOffsetFromEnd: Int?,
    ) {
        SnippetUsage.onExpanded(used)
        SnippetUsage.flushIfDue(context)
        // All three expansion paths come through here, so one line is one count per expansion.
        TypingStats.onSnippetExpanded()
        lastExpansion = LastExpansion(
            trigger = trigger,
            inserted = inserted,
            cursorWithin = inserted.length - (cursorOffsetFromEnd ?: 0),
            // Stamped by [expansionApplied] once the edit has actually been made; until then the
            // record describes no position, and an unstamped record never reverts.
            cursorEnd = -1,
        )
    }

    /**
     * Stamps the pending record with where the cursor ended up.
     *
     * The immediate path's record is made before the edit, because only the caller can perform
     * it, so the position is not known until afterwards. Calling this is what makes the record
     * usable: a record that is never stamped can never revert, which is the safe direction.
     */
    @JvmStatic
    fun expansionApplied(connection: RichInputConnection) {
        lastExpansion = lastExpansion?.copy(cursorEnd = connection.expectedSelectionEnd)
    }

    /**
     * Drops the revert record.
     *
     * Called when the text field itself changes under the expander — a new editor, or input
     * finishing — because at that point nothing it remembers describes anything any more. A
     * cursor move inside the same field is caught by the record's own position stamp instead.
     */
    @JvmStatic
    fun forget() {
        lastExpansion = null
    }

    /**
     * Undoes the expansion that just happened, if the text still shows it.
     *
     * Returns whether it did, so the caller can skip its own deletion for that keystroke. No
     * `unlearnWord`: see [lastExpansion].
     */
    @JvmStatic
    fun onBackspace(connection: RichInputConnection, context: Context): Boolean {
        // Backspace is a key that repeats, and this runs before the deletion it might replace.
        // With no record there is nothing to undo, so the keystroke must cost nothing at all —
        // not a text read, and certainly not the uncached read of what follows the cursor.
        val record = lastExpansion ?: return false
        return try {
            val revert = ExpanderEngine.revertFor(
                record,
                connection.expectedSelectionEnd,
                connection.getTextBeforeCursor(MAX_LOOKBACK, 0) ?: "",
            ) { connection.getTextAfterCursor(MAX_LOOKBACK, 0) ?: "" }
            // Either way the record is spent: a revert consumes it, and a check that failed means
            // it no longer describes the field, so keeping it could only mislead a later press.
            lastExpansion = null
            if (revert == null) {
                false
            } else {
                performRevert(connection, revert)
                TypingStats.onSnippetReverted()
                true
            }
        } catch (e: Throwable) {
            Log.e(TAG, "reverting an expansion failed, skipping", e)
            lastExpansion = null
            false
        }
    }

    /**
     * Puts the abbreviation back, through calls [RichInputConnection] keeps track of.
     *
     * Deliberately not `replaceTextAtCursor`, for two reasons the tests show. It deletes through
     * the raw input connection, leaving the cached text and the expected cursor position
     * describing text that is no longer there: the keyboard then reads both on the next
     * keystroke, and the cursor update that follows arrives as a surprise, which restarts
     * composing on the restored abbreviation and has the next separator learn it into the
     * personal dictionary. And where a composing region happens to cover exactly the text being
     * replaced, it re-commits that text instead of the replacement, so the keystroke does
     * nothing at all.
     */
    private fun performRevert(connection: RichInputConnection, revert: Revert) {
        // A revert can meet a composing region it did not create — suggestions resumed over the
        // expansion after a cursor move — and deleteTextBeforeCursor is only correct with the
        // cursor immediately after the composition.
        connection.finishComposingText()
        if (revert.afterCursor > 0) {
            // A `{cursor}` snippet left the cursor inside the expansion; move to the end of it so
            // the whole of it lies before the cursor and one tracked delete covers it.
            val end = connection.expectedSelectionEnd + revert.afterCursor
            connection.setSelection(end, end)
        }
        connection.deleteTextBeforeCursor(revert.replaced.length)
        connection.commitText(revert.insert, 1)
    }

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
        } catch (e: Throwable) {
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
        val match = findImmediate(connection, composingWord, shiftWasPressed, context, inputType)
        val found = match?.first
        // F7: a snippet whose body asks something is not inserted yet. The form opens, the
        // abbreviation stays in the field, and Done applies the expansion as one edit later.
        val replaced = if (found == null) "" else connection.getTextBeforeCursor(
            found.composingToReplace + found.committedToReplace, 0
        )?.toString() ?: ""
        if (found != null && openFormFor(
                context, match.second, found.composingToReplace, found.committedToReplace,
                // Nothing separates the trigger from what is replaced on this path: the expansion
                // fires on the trigger's own last character.
                FormTrigger(replaced, replaced, match.third, shiftWasPressed),
            )
        ) {
            lastExpansion = null
            null
        } else {
            // the caller always performs a non-null result, so this is where the record belongs;
            // and a keystroke that expanded nothing is exactly what must clear it
            if (found == null) {
                lastExpansion = null
            } else {
                val length = found.composingToReplace + found.committedToReplace
                val typed = connection.getTextBeforeCursor(length, 0)?.toString() ?: ""
                remember(context, typed, typed, found.text, found.cursorOffsetFromEnd)
            }
            found
        }
    } catch (e: Throwable) {
        Log.e(TAG, "immediate expansion failed, skipping", e)
        lastExpansion = null
        null
    }

    /**
     * What the user has typed that the snippets panel should narrow its list to.
     *
     * The same rule the insertion uses, read from the same place, so the list cannot be filtered
     * by one thing and the tap replace another.
     */
    @JvmStatic
    fun panelQuery(connection: RichInputConnection): String = try {
        // With text selected there is nothing being typed, so there is no query: a tap then
        // replaces the selection, as inserting text over a selection should, and takes no extra
        // characters with it.
        if (connection.hasSelection()) "" else
            SnippetPanel.query(connection.getTextBeforeCursor(MAX_LOOKBACK, 0) ?: "")
    } catch (e: Throwable) {
        Log.e(TAG, "reading the panel's query failed, showing everything", e)
        ""
    }

    /**
     * What tapping [snippet] in the snippets panel should insert.
     *
     * Unlike the two typing paths this is never refused: it is not guarded by the expander's
     * on/off switch, and not by [isPasswordField]. Those guards exist so that an expansion
     * nobody asked for cannot happen — a snippet pasted into a password box by accident, or
     * triggers firing for someone who turned the feature off. A tap on a row is the user asking,
     * in a panel they opened, and refusing it silently would look like the panel was broken.
     *
     * Returns the decision only; [helium314.keyboard.latin.inputlogic.InputLogic] performs it,
     * for the same reason the immediate path works that way. `null` means there is nothing to
     * insert *yet*: a snippet with an `{input:}` or a `{choice:}` opens a form instead, and
     * [formInsertion] makes the insertion when the user taps Done.
     */
    @JvmStatic
    fun panelInsertion(
        connection: RichInputConnection,
        composingWord: String,
        snippet: Snippet,
        context: Context,
    ): ImmediateExpansion? = try {
        // [panelQuery], not a second rule read from the same place. It answers "" when there is a
        // selection, so the tap replaces the selection and takes no extra characters with it.
        // Reading the text before the cursor directly looks equivalent and is not: with a
        // selection that is the text before the selection *start*, so a tap over a mid-word
        // selection deleted the rest of the word, silently.
        // A word the snippet has nothing to do with was not a search for it, and stays.
        val query = panelQuery(connection).takeIf(snippet::matches).orEmpty()
        // The one path where a selection can exist, which is why `{selection}` is reachable from
        // the panel only: typing a trigger means nothing is selected, and the chip needs a
        // non-empty query, which a selection rules out.
        val selected = connection.getSelectedText(0)
        val snippets = SnippetStore.getAll(context)
        // F7: a tap is the third way into an expansion, and placeholders that ask a question have
        // to behave here the way they do on the two typing paths — a form, not `{input:Číslo}`
        // committed to the field as written. The query split is the one [SnippetPanel.insertionFor]
        // would have made, recomputed because the form performs the insertion later, out of reach
        // of that function.
        val answered = SnippetFormParser.answerSelfEvident(snippet.expansion)
        val composing = minOf(query.length, composingWord.length)
        val opened = SnippetFormParser.fields(answered).isNotEmpty() && openFormFor(
            context,
            answered,
            composingToReplace = composing,
            committedToReplace = query.length - composing,
            // A tap carries no typed trigger and no shift, so the case rule has nothing to copy:
            // passing the stored trigger as both sides makes [ExpanderEngine.applyCase] a no-op,
            // which is what a tap should do — the user picked the snippet as it is written.
            trigger = FormTrigger(
                replacedText = query,
                typedTrigger = snippet.trigger,
                storedTrigger = snippet.trigger,
                shiftWasPressed = false,
            ),
        )
        if (opened) {
            // Nothing reaches the field until Done. [formInsertion] does the rest, including the
            // `remember` below — which must not run now, or a backspace after a form the user
            // cancelled would revert an insertion that never happened.
            null
        } else {
        val insertion = SnippetPanel.insertionFor(snippet, query, composingWord.length) {
            resolvePlaceholders(SnippetFormParser.answerSelfEvident(it), context, selected, snippets)
        }
        // What a revert puts back is what this insertion took away — the query the user had typed,
        // or the selection when it consumed one. Recording the query in the selection case would
        // record the empty string, and one backspace would then delete the whole insertion and
        // commit nothing in its place: the wrapped text destroyed by the feature meant to undo the
        // wrap. With neither, reverting simply removes the insertion, which is right.
        remember(
            context,
            selected?.toString()?.ifEmpty { query } ?: query,
            snippet.trigger,
            insertion.text,
            insertion.cursorOffsetFromEnd,
        )
        insertion
        }
    } catch (e: Throwable) {
        Log.e(TAG, "inserting a snippet from the panel failed, skipping", e)
        lastExpansion = null
        null
    }

    /**
     * What a filled-in snippet form should insert.
     *
     * The form held the answers while it was open and the field was never touched, so this runs at
     * Done: it resolves the remaining placeholders -- `{cursor}`, `{date}` and the rest belong to
     * [resolvePlaceholders], which never saw this template while the form was collecting answers --
     * and records the expansion so the next backspace reverts it, exactly as it reverts one that
     * fired without a form. The two replace counts are the ones the expansion computed before the
     * form opened: the abbreviation is still in the field, untouched, waiting to be replaced.
     */
    @JvmStatic
    fun formInsertion(
        connection: RichInputConnection,
        result: FormResult,
        context: Context,
    ): ImmediateExpansion? = try {
        val length = result.composingToReplace + result.committedToReplace
        val typed = connection.getTextBeforeCursor(length, 0)?.toString() ?: ""
        if (typed != result.replacedText) {
            // The field moved under the form -- a cursor move, an edit from somewhere else -- so
            // what this was going to replace is no longer in front of the cursor. Inserting now
            // would delete that many characters of whatever is, which is the user's own text.
            Log.i(TAG, "the field changed while the form was open, inserting nothing")
            lastExpansion = null
            null
        } else {
        // A form opened from the panel can have been opened over a selection, and `{selection}` is
        // resolved here rather than when the form opened, so the selection has to be read now. It
        // is still there: an open form swallows keystrokes, so nothing could have replaced it. On
        // the two typing paths there is never a selection and this reads null.
        val selected = connection.getSelectedText(0)
        val resolved = resolvePlaceholders(
            result.template, context, selected, SnippetStore.getAll(context)
        )
        // The case rule is the fork's own and applies to every other expansion: a trigger typed in
        // capitals expands in capitals. A form must not be the one path that drops it.
        val cased = ExpanderEngine.applyCase(
            result.typedTrigger, result.storedTrigger, resolved, result.shiftWasPressed
        )
        val expansion = ExpanderEngine.expansionOf(cased)
        // `used` is the snippet's own trigger, not the text replaced: on the delimiter path that
        // text carries the separator, and counting the use under ";zj " would leave ";zj" at zero
        // and drop it out of the panel's most-used order.
        // Same rule as the panel's own insertion: what a revert puts back is the selection when one
        // was consumed, and the typed text otherwise.
        remember(
            context,
            selected?.toString()?.ifEmpty { typed } ?: typed,
            result.typedTrigger,
            expansion.text,
            expansion.cursorOffsetFromEnd,
        )
        LastValues.remember(context, result.storedTrigger, result.lastValues)
        ImmediateExpansion(
            text = expansion.text,
            cursorOffsetFromEnd = expansion.cursorOffsetFromEnd,
            composingToReplace = result.composingToReplace,
            committedToReplace = result.committedToReplace,
        )
        }
    } catch (e: Throwable) {
        Log.e(TAG, "inserting a filled-in snippet form failed, skipping", e)
        lastExpansion = null
        null
    }

    /**
     * Opens a form for [template] if it asks anything, and reports whether it did.
     *
     * The one place all three expansion paths -- immediate, delimiter, panel tap -- ask the
     * question, so none of them can forget to.
     */
    private fun openFormFor(
        context: Context,
        template: String,
        composingToReplace: Int,
        committedToReplace: Int,
        trigger: FormTrigger,
    ): Boolean {
        // No strip, no form. The toolbar can be set to hidden, and emoji search takes the strip for
        // itself; in both cases nothing would ever draw the form, while the open form would go on
        // swallowing keystrokes -- a keyboard that looks frozen with no Done to tap. The snippet
        // then expands as it did before this feature existed, placeholder and all, which is at
        // least visible.
        if (context is LatinIME && !context.hasSuggestionStripView()) return false
        if (SnippetFormController.isOpen()) return false
        return SnippetFormController.open(
            template, composingToReplace, committedToReplace, trigger,
            LastValues.offered(context, trigger.storedTrigger),
        )
    }

    /**
     * The match, and the snippet body it came from.
     *
     * The body is needed unresolved: a form is parsed from it, and its answers are substituted into
     * it before the placeholders are resolved, so that a `{cursor}` after an `{input:}` still lands
     * where it was written.
     */
    private fun findImmediate(
        connection: RichInputConnection,
        composingWord: String,
        shiftWasPressed: Boolean,
        context: Context,
        inputType: Int,
    ): Triple<ImmediateExpansion, String, String>? {
        if (!SnippetStore.isEnabled(context) || isPasswordField(inputType)) return null
        // The gate: an immediate trigger can only complete on its own last character, and a
        // trigger ending in a separator is refused where the mode is chosen. So a keystroke whose
        // character is not one of those cannot start an expansion, and costs nothing further.
        // Empty means nobody has an immediate snippet, which is most stores — and that answer
        // comes before the text is read, so those keystrokes pay nothing at all.
        val gate = SnippetStore.immediateLastChars(context)
        if (gate.isEmpty()) return null
        // Served from RichInputConnection's own cache at this length, so this is not an IPC.
        val text = connection.getTextBeforeCursor(MAX_LOOKBACK, 0)
        if (text.isNullOrEmpty()) return null
        if (text.last() !in gate) return null
        val snippets = SnippetStore.getAll(context)
        val usable = SnippetApps.here(context, snippets)
        var body = ""
        // The engine resolves exactly one template per match, the one it chose, so this records the
        // body that won. It is the body the form is parsed from: `found.text` has already been
        // resolved, and resolving before the answers are substituted puts `{cursor}` in the wrong
        // place. The stored trigger comes the same way, for the case rule at Done.
        var trigger = ""
        val found = ExpanderEngine.immediateMatch(
            text, composingWord.length, usable, shiftWasPressed
        ) { template ->
            body = template
            trigger = storedTriggerOf(usable, template, text)
            // A field that answers itself is answered before anything else, so a single-option
            // {choice:} never reaches the text as written and never opens a form.
            resolvePlaceholders(SnippetFormParser.answerSelfEvident(template), context, snippets = snippets)
        }
        return found?.let { Triple(it, SnippetFormParser.answerSelfEvident(body), trigger) }
    }

    /** A password box is not a place to paste a stored snippet. The spec only forbids *learning*
     *  in these fields, but this is the same class of mistake. */
    /**
     * The stored trigger of the snippet that has just matched at the end of [text].
     *
     * Two snippets can hold the same body, so the body alone does not say which one was typed, and
     * what a form remembers would then be filed under the other.
     */
    private fun storedTriggerOf(snippets: List<Snippet>, body: String, text: CharSequence): String =
        snippets.filter { it.expansion == body && text.endsWith(it.trigger, ignoreCase = true) }
            .maxByOrNull { it.trigger.length }?.trigger ?: ""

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
        val usable = SnippetApps.here(context, snippets)
        if (usable.isEmpty()) return

        // The separator that was just typed is already the last character committed to the field.
        val textWithSeparator = connection.getTextBeforeCursor(MAX_LOOKBACK, 0) ?: return
        if (textWithSeparator.isEmpty()) return
        val separator = textWithSeparator.last()
        val textBeforeSeparator = textWithSeparator.subSequence(0, textWithSeparator.length - 1)

        var body = ""
        var storedTrigger = ""
        val match = ExpanderEngine.match(textBeforeSeparator, usable, shiftWasPressed) { template ->
            body = template
            storedTrigger = storedTriggerOf(usable, template, textBeforeSeparator)
            resolvePlaceholders(SnippetFormParser.answerSelfEvident(template), context, snippets = snippets)
        }
        if (match == null) {
            lastExpansion = null
            return
        }
        val (expansion, triggerLength) = match

        // F7: as on the immediate path, a body that asks something opens a form instead of being
        // inserted. The separator rides along at the end of the template, where it cannot move any
        // field's span, so Done replaces the abbreviation and its separator in one edit and the
        // cursor offset is computed over the finished text, separator included.
        if (openFormFor(
                context,
                SnippetFormParser.answerSelfEvident(body) + separator,
                0,
                triggerLength + 1,
                FormTrigger(
                    // The separator is part of what this path replaces, but not part of the
                    // trigger: the usage count and the case rule read the trigger alone.
                    replacedText = textBeforeSeparator.takeLast(triggerLength).toString() + separator,
                    typedTrigger = textBeforeSeparator.takeLast(triggerLength).toString(),
                    storedTrigger = storedTrigger,
                    shiftWasPressed = shiftWasPressed,
                ),
            )
        ) {
            lastExpansion = null
            return
        }

        // The separator is part of what this path inserts, so the record covers it and the
        // abbreviation comes back with it: reverting `;dk ` leaves `;dk `.
        val typedTrigger = textBeforeSeparator.takeLast(triggerLength).toString()
        val offsetInExpansion = expansion.cursorOffsetFromEnd
        // the cursor is moved only when the offset is positive, and then it lands one further
        // back than the expansion says, because the separator was re-inserted after it
        val offsetInInserted = if (offsetInExpansion != null && offsetInExpansion > 0) offsetInExpansion + 1 else null
        remember(context, typedTrigger + separator, typedTrigger, expansion.text + separator, offsetInInserted)

        connection.deleteTextBeforeCursor(triggerLength + 1) // the trigger plus the separator
        connection.commitText(expansion.text + separator, 1)

        val offset = expansion.cursorOffsetFromEnd
        if (offset != null && offset > 0) {
            val end = connection.getExpectedSelectionEnd()
            // -1 to land before the separator we just re-inserted.
            val pos = (end - offset - 1).coerceAtLeast(0)
            connection.setSelection(pos, pos)
        }
        // This path made its own edits, so it stamps its own record.
        expansionApplied(connection)
    }
}
