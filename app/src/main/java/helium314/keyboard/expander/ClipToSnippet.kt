// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.expander

/**
 * A clipboard history entry on its way to the new-snippet dialog (F8).
 *
 * Two things the clipboard list and the settings screen both need, kept out of either: the rule for
 * when the action is offered at all, and the text itself between the tap and the dialog.
 *
 * **Why the text is held here and not put in an `Intent`.** The dialog cannot live in the keyboard
 * — an IME window is `FLAG_NOT_FOCUSABLE`, so a view it hosts never receives key events and the
 * trigger could not be typed (see the snippet-form design) — so the text has to travel to the
 * settings activity. Both settings activities are `exported="true"`, so an extra on that intent
 * would let any installed app pre-fill the dialog, and the extra would pass through the system's
 * activity manager on the way. The keyboard and the settings activity share one process (the
 * manifest declares no `android:process`), so a field reaches the dialog without the clipboard
 * text ever leaving the app.
 *
 * [take] empties the holder, so the text is held for as long as it takes to open a dialog and no
 * longer: a user who opens the dialog and leaves without saving does not find it waiting on their
 * next visit to settings.
 */
object ClipToSnippet {

    // Written on the keyboard's thread when the user taps, read on the activity's thread as it
    // starts.
    @Volatile
    private var pending: String? = null

    /**
     * Whether the entry described by [text] and [filename] offers to become a snippet.
     *
     * [expanderEnabled] and [storeWritable] are read once per opening of the clipboard panel rather
     * than per entry, so they arrive as values rather than as a `Context`.
     *
     * An entry with a [filename] is an image — the label it may carry is a description of a
     * picture, not text the user meant to keep — and an entry that is blank would make a snippet of
     * nothing. [storeWritable] is false when the stored snippets did not parse, in which case
     * `SnippetStore` refuses every write to keep the user's only copy intact, and the dialog's Save
     * would close on nothing saved. None of the three offers, so there is never an icon here whose
     * tap does nothing.
     */
    @JvmStatic
    fun offers(
        text: String?,
        filename: String?,
        expanderEnabled: Boolean,
        storeWritable: Boolean,
    ): Boolean = expanderEnabled && storeWritable && filename == null && !text.isNullOrBlank()

    /** Holds [text] for the next [take]. Blank text is ignored: it would fill nothing in. */
    @JvmStatic
    fun offer(text: String) {
        if (text.isBlank()) return
        pending = text
    }

    /**
     * What was last offered, and empties the holder.
     *
     * Deliberately not truncated, however long the entry is. The clipboard list shortens what it
     * *displays* for drawing speed; shortening what the dialog is filled with would quietly hand
     * the user less text than they asked for, and they can see and edit the field themselves.
     */
    @JvmStatic
    fun take(): String? {
        val text = pending
        pending = null
        return text
    }

    /** Empties the holder. */
    @JvmStatic
    fun forget() {
        pending = null
    }
}
