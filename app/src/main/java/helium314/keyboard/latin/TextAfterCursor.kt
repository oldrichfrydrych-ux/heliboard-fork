// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin

/**
 * What the app last said comes right after the cursor, for as long as that has to be true.
 *
 * Asking costs a wait for the app's main thread: measured on the phone at 14 ms in the median and up
 * to 76 ms, on every update of the suggestions. The app is asked once anyway when a word is begun,
 * and typing does not change what comes after the cursor, so that answer serves the whole word.
 */
class TextAfterCursor {
    private var text: CharSequence? = null

    /** [answer] is the beginning of the text after the cursor, or null if the app did not say. */
    fun note(answer: CharSequence?) {
        text = answer
    }

    /** The cursor is, or may be, somewhere else. */
    fun forget() {
        text = null
    }

    /**
     * The text after the cursor as far as a word at the cursor is concerned, or null if the app has to
     * be asked. Only known when nothing there can belong to the word: the end of the text, or a space.
     */
    fun ifItEndsTheWord(): CharSequence? = text?.takeIf { it.isEmpty() || it[0].isWhitespace() }
}
