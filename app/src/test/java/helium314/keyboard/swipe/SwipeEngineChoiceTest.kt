// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.swipe

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Which engine answers a gesture.
 *
 * The spec wants the choice "explicit and visible in settings, so a bad engine can be swapped out
 * without a rebuild" — and the default has to be the one that changes nothing for a user who
 * sideloaded the library and everything for a user who did not.
 *
 * The decision is expressed as "may the built-in decoder answer, given that the native one did or
 * did not", because that is the only question the routing asks.
 */
class SwipeEngineChoiceTest {

    /** The default. The library decodes when it is there, and this fork's decoder fills the silence
     *  when it is not — which is the whole point of having built one. */
    @Test fun automaticLetsTheLibraryAnswerWhenItDid() {
        assertFalse(SwipeEngineChoice.AUTO.builtInAnswers(nativeAnswered = true))
    }

    @Test fun automaticAnswersWhenTheLibrarySaidNothing() {
        assertTrue(SwipeEngineChoice.AUTO.builtInAnswers(nativeAnswered = false))
    }

    /** For comparing engines, and for falling back if ours turns out worse on a given language. */
    @Test fun theLibraryOnlyChoiceNeverLetsOursAnswer() {
        assertFalse(SwipeEngineChoice.NATIVE.builtInAnswers(nativeAnswered = false))
        assertFalse(SwipeEngineChoice.NATIVE.builtInAnswers(nativeAnswered = true))
    }

    /** The other direction, which is what makes a comparison possible at all: ours wins even where
     *  the library has an answer. */
    @Test fun theBuiltInChoiceAnswersEvenWhenTheLibraryDid() {
        assertTrue(SwipeEngineChoice.BUILT_IN.builtInAnswers(nativeAnswered = true))
    }

    @Test fun theStoredValuesMapToTheChoices() {
        assertEquals(SwipeEngineChoice.AUTO, SwipeEngineChoice.from("auto"))
        assertEquals(SwipeEngineChoice.NATIVE, SwipeEngineChoice.from("native"))
        assertEquals(SwipeEngineChoice.BUILT_IN, SwipeEngineChoice.from("builtin"))
    }

    /** A preference written by a newer build, or never written at all, must not disable gesture
     *  typing — it falls back to the default rather than to nothing. */
    @Test fun anUnknownOrMissingValueIsTheDefault() {
        assertEquals(SwipeEngineChoice.AUTO, SwipeEngineChoice.from(null))
        assertEquals(SwipeEngineChoice.AUTO, SwipeEngineChoice.from(""))
        assertEquals(SwipeEngineChoice.AUTO, SwipeEngineChoice.from("neural-something"))
    }

    /** Every choice has a stored value, and the round trip holds — a value that does not survive
     *  being written and read is a setting that silently resets. */
    @Test fun everyChoiceSurvivesARoundTrip() {
        for (choice in SwipeEngineChoice.entries) {
            assertEquals(choice, SwipeEngineChoice.from(choice.stored))
        }
    }

    // --- The policy engine ---------------------------------------------------------------------
    //
    // A second native path. `nativeMayBeCalled` exists because "is the native decoder reachable" is
    // no longer one question: the sideloaded library and this fork's own policy are two different
    // decoders behind the same JNI call, and they cannot both be in the process -- JniUtils loads
    // the built-in library only when the sideloaded one is absent.

    /** [SwipeEngineChoice.AUTO] is the default on every phone, so the policy must not change what it
     *  does: the library where it exists, the Kotlin decoder where it does not. Routing the default
     *  to an unmeasured engine would change every user's keyboard without anyone choosing it
     *  (Olda's decision, 2026-12-12). */
    @Test fun autoIsUnchangedByThePolicy() {
        assertFalse(SwipeEngineChoice.AUTO.nativeMayBeCalled(
                policyPresent = true, libraryPresent = false))
        assertTrue(SwipeEngineChoice.AUTO.builtInAnswers(nativeAnswered = false))
    }

    @Test fun autoStillCallsTheLibraryWhenItIsThere() {
        assertTrue(SwipeEngineChoice.AUTO.nativeMayBeCalled(
                policyPresent = true, libraryPresent = true))
    }

    @Test fun policyCallsNativeOnlyWhenThePolicyIsReallyInTheProcess() {
        assertTrue(SwipeEngineChoice.POLICY.nativeMayBeCalled(
                policyPresent = true, libraryPresent = false))
        assertFalse(SwipeEngineChoice.POLICY.nativeMayBeCalled(
                policyPresent = false, libraryPresent = false))
    }

    /** The two libraries never coexist, so with the blob loaded our policy is not in the process at
     *  all. [SwipeEngineChoice.POLICY] must then refuse rather than quietly become
     *  [SwipeEngineChoice.NATIVE] -- a measurement run against the wrong decoder is worse than no
     *  measurement. */
    @Test fun policyRefusesWhenTheSideloadedLibraryReplacedOurs() {
        assertFalse(SwipeEngineChoice.POLICY.nativeMayBeCalled(
                policyPresent = true, libraryPresent = true))
    }

    /** Whatever the policy answers, including nothing. Otherwise a measurement of the policy would
     *  silently be a measurement of the two engines together. */
    @Test fun policyNeverLetsTheKotlinDecoderAnswer() {
        assertFalse(SwipeEngineChoice.POLICY.builtInAnswers(nativeAnswered = false))
        assertFalse(SwipeEngineChoice.POLICY.builtInAnswers(nativeAnswered = true))
    }

    /** The library-only choice asks for the library, and nothing else stands in for it. */
    @Test fun theLibraryOnlyChoiceCallsNativeOnlyWithTheLibrary() {
        assertTrue(SwipeEngineChoice.NATIVE.nativeMayBeCalled(
                policyPresent = true, libraryPresent = true))
        assertFalse(SwipeEngineChoice.NATIVE.nativeMayBeCalled(
                policyPresent = true, libraryPresent = false))
    }

    /** The built-in choice is the Kotlin decoder alone: no native call at all, so a comparison
     *  against it is not contaminated by a native answer. */
    @Test fun theBuiltInChoiceNeverCallsNative() {
        assertFalse(SwipeEngineChoice.BUILT_IN.nativeMayBeCalled(
                policyPresent = true, libraryPresent = true))
    }

    /** `Suggest.kt` asks [SwipeTyping], not the enum, so that the preference is read in one place
     *  and the upstream file keeps a one-expression change. With no preference reachable — which is
     *  what a unit test has, and what the keyboard has before `SwipeTyping.start` — the answer must
     *  be [SwipeEngineChoice.AUTO]'s: the library where it exists, and no native call where it does
     *  not. A default that called native without a library is the SIGSEGV this fork already paid
     *  for once. */
    @Test fun theRoutingSwipeTypingExposesDefaultsToAuto() {
        assertFalse(SwipeTyping.nativeMayBeCalled(policyPresent = true, libraryPresent = false))
        assertTrue(SwipeTyping.nativeMayBeCalled(policyPresent = true, libraryPresent = true))
    }

    @Test fun anUnknownStoredValueStillFallsBackToAuto() {
        assertEquals(SwipeEngineChoice.POLICY, SwipeEngineChoice.from("policy"))
        assertEquals(SwipeEngineChoice.AUTO, SwipeEngineChoice.from("nonsense"))
    }

    /**
     * A phone that had the policy engine selected must not lose gesture typing.
     *
     * The policy is archived (`specs/2026-12-18-native-decoder-archive-design.md`), so `POLICY`
     * leaves the enum and a preference still holding `"policy"` stops matching — falling to
     * [SwipeEngineChoice.AUTO] by the same path that handles a value written by a newer build.
     *
     * That behaviour is incidental. Nothing in `from` says this value in particular must keep a
     * keyboard working, and the next person to touch the fallback would have no way of knowing it
     * must not break. Hence a test of its own rather than one more line in the unknown-value one.
     */
    @Test fun aPhoneThatHadThePolicySelectedFallsBackToAuto() {
        assertEquals(SwipeEngineChoice.AUTO, SwipeEngineChoice.from("policy"))
    }
}
