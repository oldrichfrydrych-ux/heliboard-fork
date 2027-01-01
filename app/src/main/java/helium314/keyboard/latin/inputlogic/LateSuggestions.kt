// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.inputlogic

import android.os.Handler
import helium314.keyboard.latin.suggestions.SuggestedWords
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.function.BooleanSupplier

/**
 * One update of the suggestion strip that is being worked on while the user goes on typing.
 *
 * The main thread used to wait for it, up to `GET_SUGGESTED_WORDS_TIMEOUT`, and whatever the
 * keyboard should have drawn meanwhile was late. Now the words are shown when they are ready, if
 * they are still about what is in the field.
 *
 * Everything here runs on the main thread except what is in [Answer].
 */
class LateSuggestions(private val ui: Handler) {

    /** The worker's side of one update. */
    inner class Answer internal constructor(internal val stillWanted: BooleanSupplier, internal val show: Show) {
        private val done = CountDownLatch(1)

        @Volatile internal var words: SuggestedWords? = null
            private set

        /** Whether anybody still waits for this. */
        val isAwaited: Boolean get() = awaited === this

        /**
         * Runs [work], which ends in [onReady], unless nobody waits for it any more: a space may by
         * then be waiting for the update queued behind this one.
         */
        fun work(work: Runnable) {
            try {
                if (isAwaited) work.run()
            } finally {
                done.countDown()
            }
        }

        internal fun isDoneWithin(timeoutMillis: Long) = done.await(timeoutMillis, TimeUnit.MILLISECONDS)

        /** Takes the words over to the main thread and shows them there. */
        fun onReady(words: SuggestedWords) {
            this.words = words
            ui.post {
                if (isAwaited) {
                    awaited = null
                    if (stillWanted.asBoolean) show.show(words)
                }
            }
        }
    }

    fun interface Show {
        fun show(words: SuggestedWords)
    }

    @Volatile private var awaited: Answer? = null

    /** Whether an update was started and its words are not on the strip yet. */
    val isUnderWay: Boolean get() = awaited != null

    /**
     * Waits for the update under way, for a commit that depends on it.
     *
     * Dropping it and asking again would count the time from the beginning while the worker is still
     * busy with the first one, and on a slow phone the space would then go without its correction.
     *
     * @return whether that settles it. If not, there was nothing to wait for or its words are about
     *  another text, and the worker is free for the update that is needed instead.
     */
    fun finish(timeoutMillis: Long): Boolean {
        val answer = awaited ?: return false
        val wanted = answer.stillWanted.asBoolean
        if (!wanted) drop() // so that it is not even begun, if it has not been
        answer.isDoneWithin(timeoutMillis)
        drop()
        if (wanted) answer.words?.let { answer.show.show(it) }
        return wanted
    }

    /** Forgets the update under way. Its words are not shown when they come. */
    fun drop() {
        awaited = null
    }

    /**
     * Starts waiting for an update, in place of any before it.
     *
     * @param stillWanted asked once the words are here. The strip keeps what it has if it says no:
     *  whatever changed the text has asked for an update of its own.
     */
    fun await(stillWanted: BooleanSupplier, show: Show): Answer =
        Answer(stillWanted, show).also { awaited = it }
}
