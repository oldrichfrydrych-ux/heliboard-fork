// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.swipe

import helium314.keyboard.keyboard.Keyboard

/**
 * Something that turns a gesture into words.
 *
 * Two implementations: the native library the user may have sideloaded, which stays engine 1 and
 * keeps priority so nothing regresses for whoever has it, and [BuiltInSwipeEngine], which is why
 * gesture typing can exist in this fork at all. Selection is explicit in settings, so a bad engine
 * can be swapped without a rebuild.
 *
 * Takes the sampled points rather than a gesture wrapper: a [SwipePoint] already carries x, y and
 * milliseconds, which is everything the spec's `SwipeGesture` was to hold.
 *
 * **An engine never throws.** It is called from the batch-input thread while a finger is moving,
 * where nothing catches; an engine that cannot decode returns nothing.
 */
interface SwipeEngine {
    fun decode(points: List<SwipePoint>, keyboard: Keyboard, max: Int = 3): List<SwipeCandidate>
}
