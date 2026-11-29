// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.swipe

import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * The gate that used to ask for Google's library.
 *
 * Five places decided what the user could reach by asking whether a proprietary binary was present
 * — including the one that builds the settings tree, so a keyboard without the blob had nowhere to
 * turn gesture typing on. This is the question they should have been asking.
 */
class GestureAvailabilityTest {

    /** The whole point of the fork's decoder: no sideloaded library needed. The test runs on a JVM
     *  with no native library at all, which is the case being asserted. */
    @Test fun gestureDecodingIsAvailableWithoutTheProprietaryLibrary() {
        assertTrue(GestureAvailability.gestureDecodingAvailable())
    }

    /** And asking must not load `JniUtils`, which looks for a library that is not here. If the
     *  short circuit were lost, this test would fail on the class-init, not on the assertion. */
    @Test fun askingDoesNotTouchTheNativeLibraryLoader() {
        repeat(3) { assertTrue(GestureAvailability.gestureDecodingAvailable()) }
        assertTrue(GestureAvailability.BUILT_IN_ENGINE_PRESENT)
    }
}
