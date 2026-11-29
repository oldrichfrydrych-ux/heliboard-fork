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
     * True when something can decode a gesture — this fork's decoder, or a sideloaded library.
     *
     * The built-in engine is checked first, and the short circuit matters: it keeps `JniUtils` from
     * being loaded, and loading it looks for a native library that is not there off a device.
     */
    @JvmStatic
    fun gestureDecodingAvailable(): Boolean =
        BUILT_IN_ENGINE_PRESENT || helium314.keyboard.latin.utils.JniUtils.sHaveGestureLib
}
