// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.swipe

import androidx.annotation.StringRes
import helium314.keyboard.latin.R

/**
 * What the keyboard knows about its own gesture vocabulary.
 *
 * A nullable index could not carry this. `null` meant "not started", "building", "built from
 * nothing" and "every dictionary failed" at once, and the keyboard behaves the same in all four —
 * a gesture offers nothing — but the user's position is completely different in each. Only one of
 * them is worth telling them something is coming, and one of them is a fault they can act on.
 */
enum class SwipeBuildState {
    /** No installed dictionary to build from. Nothing is coming; importing one changes that. */
    NOTHING_TO_INDEX,

    /** Being built, or not started yet. The only state that promises anything. */
    PREPARING,

    /** There is a vocabulary. */
    READY,

    /**
     * At least one dictionary could not be walked.
     *
     * The build is **not cached** in this state, so the next process start tries again — which is
     * the whole reason the state exists.
     *
     * Gestures are not necessarily dead here. When some dictionaries walked and others did not,
     * the partial index is published and decoded from, because one bad dictionary must not cost
     * the user a good one; the state says the vocabulary is incomplete, not that it is missing.
     * Only when nothing at all came out is there no index to offer from.
     */
    FAILED,
}

/**
 * What to tell the user, in the gesture settings screen.
 *
 * Only [SwipeBuildState.PREPARING] says anything is coming. The design's anti-goal is a message
 * that promises a feature which will not arrive, and three of these four states cannot keep that
 * promise — so none of them makes it.
 *
 * No progress and no estimate: per-word walk cost varies about threefold across the dictionary, so
 * anything extrapolated from early progress would be wrong by that much.
 */
@StringRes
fun SwipeBuildState.messageRes(): Int = when (this) {
    SwipeBuildState.NOTHING_TO_INDEX -> R.string.swipe_index_none
    SwipeBuildState.PREPARING -> R.string.swipe_index_preparing
    SwipeBuildState.READY -> R.string.swipe_index_ready
    SwipeBuildState.FAILED -> R.string.swipe_index_failed
}
