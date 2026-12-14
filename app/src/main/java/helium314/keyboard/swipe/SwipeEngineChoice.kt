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

    /** Only this fork's **own native** gesture policy, compiled into `libjni_latinime.so`, which
     *  decodes straight off the `.dict` trie.
     *
     *  Off until it is selected. [AUTO] deliberately does not route here, and that is not an
     *  oversight to tidy up later: the policy is unmeasured, and making it the default would change
     *  every user's keyboard without anyone choosing it. When it beats the Kotlin decoder on held-out
     *  data, promoting it is a decision with a number behind it (Olda's decision, 2026-12-12). */
    POLICY("policy"),
    ;

    /** Whether the built-in decoder may answer this gesture. */
    fun builtInAnswers(nativeAnswered: Boolean): Boolean = when (this) {
        AUTO -> !nativeAnswered
        NATIVE -> false
        BUILT_IN -> true
        // Whatever the policy answers, including nothing. Otherwise measuring the policy would
        // silently be measuring the two engines together.
        POLICY -> false
    }

    /**
     * Whether the native decoder may be handed this gesture.
     *
     * Two decoders sit behind one JNI call and they cannot coexist: `JniUtils` loads this fork's
     * `libjni_latinime.so` only when the sideloaded `libjni_latinimegoogle.so` is absent. So
     * "is the native path reachable" is two questions now, and the caller answers both —
     * [policyPresent] for this build carrying the policy, [libraryPresent] for
     * `JniUtils.sHaveGestureLib`.
     *
     * [POLICY] refuses when the library is loaded instead of falling through to it. A measurement
     * run against the wrong decoder is worse than no measurement, and silence is a visible failure
     * where a quiet alias is not.
     */
    fun nativeMayBeCalled(policyPresent: Boolean, libraryPresent: Boolean): Boolean = when (this) {
        AUTO -> libraryPresent
        NATIVE -> libraryPresent
        BUILT_IN -> false
        POLICY -> policyPresent && !libraryPresent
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
