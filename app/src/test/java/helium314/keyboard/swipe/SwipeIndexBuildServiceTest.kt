// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.swipe

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The two things about the build service that can be tested without a device.
 *
 * Everything else about it — whether Android lets an IME start a foreground service at all, whether
 * the notification is visible, whether the walk survives — is a platform question, and the only
 * honest answer to those comes from `adb`. See
 * `docs/superpowers/notes/2026-11-30-swipe-service-spike.md`.
 *
 * Neither test mocks `Context`. A unit test here has no Android framework, so
 * `Intent(context, Service::class.java)` throws "not mocked" before any start call is reached — a
 * test built that way would pass because the mocking failed, not because the code caught what the
 * platform throws.
 */
class SwipeIndexBuildServiceTest {

    /**
     * An IME that crashes takes the keyboard with it. From API 34 `startForegroundService` throws
     * `ForegroundServiceStartNotAllowedException` when the app is not in a state allowed to start
     * one, and this is called from `onWindowShown` — on the main thread, every time the keyboard
     * appears.
     */
    @Test fun requestingABuildNeverThrowsWhenThePlatformRefuses() {
        var attempted = false
        SwipeIndexBuildService.requestBuild {
            attempted = true
            throw IllegalStateException("not allowed to start a foreground service")
        }
        assertTrue(attempted, "the start was never attempted, so nothing was proven")
    }

    /** `onWindowShown` fires on every keyboard appearance — dozens of times an hour. One build. */
    @Test fun theBuildIsAskedForOnceHoweverOftenTheKeyboardAppears() {
        val once = Once()
        var asked = 0
        repeat(20) { once.run { asked++ } }
        assertEquals(1, asked, "a build was asked for more than once")
    }

    /**
     * `onStartCommand` reports the spike's answer through [SwipeLog], and nothing above it catches.
     * The keyboard's own logger delegates to `android.util.Log`, which throws off a device — which
     * is where this test runs.
     */
    @Test fun reportingSuccessDoesNotThrowWhereThereIsNoAndroidLog() {
        SwipeLog.info("SwipeIndexBuildServiceTest", "running in the foreground")
    }

    /** A failure inside the action must not latch it open for a retry that never comes. */
    @Test fun anActionThatThrowsStillCountsAsHavingHappened() {
        val once = Once()
        var asked = 0
        runCatching { once.run { asked++; throw IllegalStateException("refused") } }
        once.run { asked++ }
        assertEquals(1, asked, "the latch reopened after a failure")
    }
}
