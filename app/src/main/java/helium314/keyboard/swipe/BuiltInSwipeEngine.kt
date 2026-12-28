// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.swipe

import helium314.keyboard.keyboard.Keyboard


/**
 * Gesture decoding with no proprietary library: this fork's own decoder behind [SwipeEngine].
 *
 * The index arrives as a function rather than an object because it is built on a background thread
 * from the installed dictionaries, and is **null until it is ready**. That null is how "not built
 * yet" reaches a gesture, and the answer to it is silence — the caller falls back to whatever the
 * dictionaries alone offer.
 *
 * One [SwipeDecoder] per index, kept for every gesture on it. The decoder owns the letter buckets
 * and the cached ideal path lengths, which together took the gate walk from 1 305 µs to 867 µs on
 * the phone; rebuilding it per gesture would discard both every time.
 *
 * Nothing escapes [decode]. It runs on the batch-input thread while a finger is still moving, where
 * nothing above it catches, and the expander's placeholder regex is the standing reminder of what a
 * throw there costs: `Throwable`, because a class-init failure and `OutOfMemoryError` are not
 * `Exception`s.
 */
class BuiltInSwipeEngine(
    /** Whether the user blocks offensive words. Asked per gesture, so the setting holds at once. */
    private val blockOffensive: () -> Boolean = { true },
    private val indexSource: () -> WordIndex?,
) : SwipeEngine {

    private class Cached(val index: WordIndex, val decoder: SwipeDecoder)

    @Volatile private var cached: Cached? = null

    override fun decode(points: List<SwipePoint>, keyboard: Keyboard, max: Int): List<SwipeCandidate> =
        try {
            val index = indexSource()
            if (index == null || index.words.isEmpty()) emptyList()
            else decoderFor(index).decode(points, KeyboardKeyMap.of(keyboard), max, blockOffensive())
        } catch (t: Throwable) {
            report(t)
            emptyList()
        }

    @Volatile private var reported = false

    /** Said once per engine: a decode runs repeatedly while a finger is moving, and a persistent
     *  fault would otherwise write a stack trace per batch update. [SwipeLog] holds the guard that
     *  keeps a report from becoming the failure. */
    private fun report(t: Throwable) {
        if (reported) return
        reported = true
        SwipeLog.error(TAG, "swipe decoding failed; offering no gesture suggestions", t)
    }

    /**
     * Prepares this engine for [index], off the thread that decodes.
     *
     * Building the decoder means building the letter buckets for every word in the index — a
     * hundred thousand map inserts at the shipped cap. Done lazily inside [decode] that lands on
     * the batch-input thread during the user's first swipe after an index appears, which is the
     * thread with the 50 ms budget. The index service calls this as soon as it publishes.
     */
    fun warm(index: WordIndex) {
        try {
            decoderFor(index)
        } catch (t: Throwable) {
            report(t)
        }
    }

    /** The decoder for [index], built on first use and kept until the index is replaced. */
    internal fun decoderFor(index: WordIndex): SwipeDecoder {
        cached?.let { if (it.index === index) return it.decoder }
        val decoder = SwipeDecoder(index)
        cached = Cached(index, decoder)
        return decoder
    }

    private companion object {
        const val TAG = "BuiltInSwipeEngine"
    }
}
