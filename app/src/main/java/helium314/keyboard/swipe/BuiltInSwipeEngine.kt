// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.swipe

import helium314.keyboard.keyboard.Keyboard
import helium314.keyboard.latin.utils.Log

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
class BuiltInSwipeEngine(private val indexSource: () -> WordIndex?) : SwipeEngine {

    private class Cached(val index: WordIndex, val decoder: SwipeDecoder)

    @Volatile private var cached: Cached? = null

    override fun decode(points: List<SwipePoint>, keyboard: Keyboard, max: Int): List<SwipeCandidate> =
        try {
            val index = indexSource()
            if (index == null || index.words.isEmpty()) emptyList()
            else decoderFor(index).decode(points, KeyboardKeyMap.of(keyboard), max)
        } catch (t: Throwable) {
            report(t)
            emptyList()
        }

    @Volatile private var reported = false

    /**
     * Said once per engine, and never allowed to throw.
     *
     * Once, because a decode runs repeatedly while a finger is moving and a persistent fault would
     * otherwise write a stack trace per batch update. Guarded, because a safety net whose logging
     * can throw is not a safety net — `android.util.Log` is unavailable off a device, which is
     * where this class is tested.
     */
    private fun report(t: Throwable) {
        if (reported) return
        reported = true
        try {
            Log.e(TAG, "swipe decoding failed; offering no gesture suggestions", t)
        } catch (_: Throwable) {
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
