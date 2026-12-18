// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.swipe

/**
 * Whether a backspace straight after a gesture is an ask for the other candidates.
 *
 * Today that keystroke deletes the whole gestured word, unlearns it and marks it rejected
 * (`InputLogic.handleBackspaceEvent`). Deleting a whole word on one keypress is a drastic reading of
 * the key, and the word the user wanted is usually sitting just behind the three the strip has room
 * for -- F3 decodes eight and the strip shows three. So the first press offers those instead, and
 * the second press deletes, exactly as the first does today.
 *
 * ### Why the decision is here and not in the `if`
 *
 * `handleBackspaceEvent` is Java, deep in the input path and reachable only with most of an IME
 * around it. The conditions that are genuinely the keystroke's own -- key repeat, delete-word,
 * composing, batch mode -- stay there as the `if`'s terms. The part with a rule in it lives here,
 * where a test can reach it.
 *
 * ### Why asking and having offered are two calls
 *
 * Only the suggestion strip knows whether there is anything past it to show; it says so by returning
 * false from `showMoreSuggestions()`. So the word is marked **after** the strip has agreed to open,
 * never before. Marking first would spend the user's one non-destructive press on a panel that never
 * appeared, and the next press would delete a word they had never been shown alternatives for.
 */
// Public, not internal, for the same reason TextExpanderController is: InputLogic is Java, and an
// internal Kotlin function reached from Java depends on name mangling that varies by module name.
object SwipeAlternatives {

    /**
     * The gestured word the panel was last opened for.
     *
     * One word, not a set: the question is only ever about the word currently composing, and a
     * second gesture replaces it. Keeping a set would remember words the user has long since left.
     */
    private var offeredFor: String? = null

    /** Whether this backspace should offer the other candidates rather than delete. */
    @Synchronized fun wouldOffer(word: String): Boolean = word.isNotEmpty() && offeredFor != word

    /** Called once the strip has actually opened the panel. */
    @Synchronized fun offered(word: String) {
        offeredFor = word
    }

    /**
     * Forgets the word, so the next backspace on it offers again.
     *
     * Called when the composing word is committed or a new field is started: without it a word
     * committed, retyped by gesture and backspaced would be deleted on the first press, because the
     * keyboard would still think it had already shown the alternatives.
     */
    @Synchronized fun reset() {
        offeredFor = null
    }
}
