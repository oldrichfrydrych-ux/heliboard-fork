// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.stats

import android.content.Context
import helium314.keyboard.latin.utils.InputTypeUtils

/**
 * The counters. Counts only, never a word.
 *
 * Every method here is called from the keyboard's own thread, so each one is an increment on a map
 * in memory and a return. Nothing reads or writes a file; [onInputFinished] does that, once, when
 * the keyboard goes away.
 *
 * These hooks fire **per word**, not per keystroke -- `onWordCommitUserTyped` at a word boundary,
 * `onBackspaceWordDelete` when a whole word goes. That is why asking for the date on each one is
 * affordable.
 *
 * ### The gate is closed until a field opens it
 *
 * [counting] starts false and is set by [onInputStarted] from the field's own input type. A field
 * that never announced itself is therefore not counted, rather than counted by default -- which is
 * the safe direction when getting it wrong means counting in a password box.
 */
object TypingStats {

    private var counting = false

    /**
     * Whether the last committed word came from a gesture, and nothing has happened since.
     *
     * This is what makes "tahy hned opravené backspacem" mean *hned*: one word later is a different
     * signal, and a second backspace is the same correction, not another one. The same one-slot
     * shape `TextExpanderController` uses for its undo, and kept here rather than in `InputLogic`.
     */
    private var gestureAwaitingVerdict = false

    private val pending = mutableMapOf<String, DayCounts>()

    @Synchronized
    fun onInputStarted(inputType: Int, incognito: Boolean) {
        counting = !incognito &&
            !InputTypeUtils.isPasswordInputType(inputType) &&
            !InputTypeUtils.isVisiblePasswordInputType(inputType)
        gestureAwaitingVerdict = false
    }

    /** Hands what has been counted to [TypingStatsStore.writer]. The keyboard is being hidden, on the
     *  main thread, and does not wait for a file. */
    @Synchronized
    fun onInputFinished(context: Context) {
        gestureAwaitingVerdict = false
        if (pending.isEmpty()) return
        val toWrite = pending.values.toList()
        pending.clear()
        val application = context.applicationContext
        TypingStatsStore.writer.execute { toWrite.forEach { TypingStatsStore.record(application, it) } }
    }

    @Synchronized
    fun onWordCommitted(isBatchMode: Boolean) {
        if (!counting) return
        if (isBatchMode) add { it.copy(swipes = it.swipes + 1) }
        else add { it.copy(wordsTyped = it.wordsTyped + 1) }
        gestureAwaitingVerdict = isBatchMode
    }

    @Synchronized
    fun onBackspaceWordDelete() {
        if (!counting || !gestureAwaitingVerdict) return
        gestureAwaitingVerdict = false
        add { it.copy(swipesUndone = it.swipesUndone + 1) }
    }

    @Synchronized
    fun onAutocorrectReverted() {
        if (!counting) return
        add { it.copy(autocorrectsReverted = it.autocorrectsReverted + 1) }
    }

    @Synchronized
    fun onSnippetExpanded() {
        if (!counting) return
        add { it.copy(snippetsExpanded = it.snippetsExpanded + 1) }
    }

    @Synchronized
    fun onSnippetReverted() {
        if (!counting) return
        add { it.copy(snippetsReverted = it.snippetsReverted + 1) }
    }

    /**
     * Counts against today.
     *
     * Keyed by day rather than held as one record, so a session that runs past midnight puts its
     * later words on the new day instead of adding them to yesterday's.
     */
    private inline fun add(change: (DayCounts) -> DayCounts) {
        val day = TypingStatsStore.today()
        pending[day] = change(pending[day] ?: DayCounts(day))
    }

    internal fun pendingFor(day: String): DayCounts = pending[day] ?: DayCounts(day)

    @Synchronized
    internal fun resetForTest() {
        pending.clear()
        counting = false
        gestureAwaitingVerdict = false
    }
}
