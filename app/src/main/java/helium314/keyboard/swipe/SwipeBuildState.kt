// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.swipe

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
     * the whole reason the state exists. A gesture here is met with silence rather than a promise:
     * silence is honest, and "preparing" would not be.
     */
    FAILED,
}
