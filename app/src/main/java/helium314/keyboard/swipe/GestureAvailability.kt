// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.swipe

/**
 * Whether gesture typing can be offered at all.
 *
 * This replaces `JniUtils.sHaveGestureLib` at the places that gate what the **user** can reach:
 * whether gesture input is enabled, whether the gesture settings tree is built, whether the
 * correction screen shows gesture options, and whether the welcome wizard mentions it. Before this,
 * every one of them asked "is Google's library here?", so a keyboard without the blob had nowhere
 * to even turn gesture typing on — the settings tree was removed before it was drawn.
 *
 * The sites that gate the **NLnet gesture-data gathering and upload** keep asking for
 * `sHaveGestureLib`, and must: that project collects data about the closed library specifically.
 *
 * It deliberately does **not** consult which engine is selected, or whether a vocabulary has been
 * built yet. "Can gesture typing be offered" and "which engine decodes" are different questions,
 * and tying them together would hide the setting that turns it back on from a user who turned it
 * off.
 */
object GestureAvailability {

    /**
     * Whether this build carries the decoder.
     *
     * Always true, and a constant rather than nothing at all: the places below are then already
     * asking the right question if a build ever ships without it.
     */
    const val BUILT_IN_ENGINE_PRESENT = true

    /**
     * Whether this build's own native gesture policy is compiled into `libjni_latinime.so`.
     *
     * **False since the policy was archived** (`specs/2026-12-18-native-decoder-archive-design.md`).
     * The decoder, its tests and its gtest build left the tree; `suggest/core` is upstream's again.
     * The constant is kept rather than deleted along with everything else, because the routing it
     * feeds — [SwipeEngineChoice.nativeMayBeCalled] — still has to ask whether a native call is safe
     * at all, and answering that with a literal `false` at the call site would hide which question
     * was being answered.
     *
     * The older comment here said a constant lets the routing "ask the right question already if a
     * build ever ships without it". This is that build.
     *
     * It is **not** the same question as [nativeCanDecodeGestures] — that one asks for the
     * sideloaded library, which is now the only native decoder there is.
     */
    const val BUILT_IN_POLICY_PRESENT = false

    /**
     * True when something can decode a gesture — this fork's decoder, or a sideloaded library.
     *
     * The built-in engine is checked first, and the short circuit matters: it keeps `JniUtils` from
     * being loaded, and loading it looks for a native library that is not there off a device.
     */
    @JvmStatic
    fun gestureDecodingAvailable(): Boolean =
        BUILT_IN_ENGINE_PRESENT || helium314.keyboard.latin.utils.JniUtils.sHaveGestureLib

    /**
     * Whether the **native** decoder may be handed a gesture.
     *
     * A different question from [gestureDecodingAvailable], and confusing the two cost the
     * keyboard its life on the first swipe ever made on a phone. The gesture decoder is stripped
     * from the released AOSP sources, so the open `libjni_latinime.so` that ships here has
     * `Suggest::getSuggestions` present with its internals null: handing it a batch input
     * dereferences zero and the process dies with SIGSEGV. That is a native crash — no Kotlin
     * `catch (Throwable)` anywhere above it makes any difference.
     *
     * Upstream never reaches that call, because `sHaveGestureLib` gates gesture input off
     * entirely when the library is missing. This fork deliberately removed that gate so gesture
     * typing could be turned on without the blob — which means the flag has to gate **this call**
     * instead.
     *
     * Unlike [gestureDecodingAvailable] this does load `JniUtils`, and must: the answer is the
     * library's presence and nothing else. Every caller is already past the JNI boundary.
     */
    @JvmStatic
    fun nativeCanDecodeGestures(): Boolean = helium314.keyboard.latin.utils.JniUtils.sHaveGestureLib
}
