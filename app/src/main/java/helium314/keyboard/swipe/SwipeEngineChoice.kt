// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.swipe

/**
 * Which engine answers a gesture.
 *
 * The spec asks for the choice to be "explicit and visible in settings, so a bad engine can be
 * swapped out without a rebuild" — and for a reason: the fork's decoder is measurably short of the
 * spec's accuracy targets, and until that changes a user with the sideloaded library should be able
 * to keep it, compare the two, or go back.
 *
 * The question the routing asks is only ever "may the built-in decoder answer, given that the
 * native one did or did not", so that is what this decides.
 *
 * **There is no "off" here**, although the plan listed one. Gesture typing already has an on/off
 * switch in `PREF_GESTURE_INPUT`, and a second one would be two controls for one thing — the kind
 * of setting that leaves someone unable to find which of them turned their keyboard off.
 */
enum class SwipeEngineChoice(val stored: String) {

    /** The library when it is there, this fork's decoder when it is not. Nothing changes for a user
     *  who sideloaded it; everything changes for a user who did not. */
    AUTO("auto"),

    /** Only the sideloaded library. For going back, and for measuring against. */
    NATIVE("native"),

    /** Only this fork's decoder, even where the library has an answer. The other half of a
     *  comparison. */
    BUILT_IN("builtin"),
    ;

    /** Whether the built-in decoder may answer this gesture. */
    fun builtInAnswers(nativeAnswered: Boolean): Boolean = when (this) {
        AUTO -> !nativeAnswered
        NATIVE -> false
        BUILT_IN -> true
    }

    companion object {
        /** The choice for a stored value, defaulting for anything unrecognised.
         *
         *  Unrecognised means a preference written by a newer build, or never written at all, and
         *  the answer to both is the default rather than no gesture typing. */
        fun from(value: String?): SwipeEngineChoice =
            entries.firstOrNull { it.stored == value } ?: AUTO
    }
}
