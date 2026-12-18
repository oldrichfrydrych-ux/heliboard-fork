// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.swipe

import helium314.keyboard.latin.define.DebugFlags
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * That a per-decode log line costs nothing when nobody is reading it.
 *
 * Two of these ran on every gesture, unconditionally, and the first one calls `state()` just to
 * build its message. The lambda is the point: gating only the write would still pay for the
 * string.
 */
@RunWith(RobolectricTestRunner::class)
class SwipeLogTest {

    @AfterTest fun leaveDebugModeOff() {
        DebugFlags.DEBUG_ENABLED = false
    }

    @Test fun aDecodeLineIsNotEvenBuiltWhenDebugModeIsOff() {
        DebugFlags.DEBUG_ENABLED = false
        var built = false

        SwipeLog.debug("SwipeLogTest") { built = true; "whatever" }

        assertFalse(built, "built the message for a line nobody logs")
    }

    @Test fun aDecodeLineIsBuiltWhenDebugModeIsOn() {
        DebugFlags.DEBUG_ENABLED = true
        var built = false

        SwipeLog.debug("SwipeLogTest") { built = true; "whatever" }

        assertTrue(built, "debug mode is on and the line was skipped anyway")
    }

    /** SwipeLog exists because this package logs from catch blocks on threads with nothing above
     *  them, so its own logging must not be what throws. */
    @Test fun aMessageThatThrowsDoesNotEscape() {
        DebugFlags.DEBUG_ENABLED = true

        SwipeLog.debug("SwipeLogTest") { throw IllegalStateException("from the message") }
    }
}
