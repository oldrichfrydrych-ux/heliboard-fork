// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.swipe

import helium314.keyboard.latin.define.DebugFlags
import helium314.keyboard.latin.utils.Log

/**
 * Logging that cannot itself fail.
 *
 * Every report in this package comes from a `catch` block: the decoder runs on the batch-input
 * thread while a finger is moving, and the index builder runs on its own, neither with anything
 * above it to catch. **A safety net whose logging can throw is not a safety net** — and the
 * keyboard's `Log` delegates to `android.util.Log`, which throws off a device, which is exactly
 * where this package is tested.
 *
 * So the guard is here once rather than repeated at every call, and nothing in this package calls
 * the keyboard's logger directly.
 */
internal object SwipeLog {
    /** For the one thing in this package worth saying when nothing went wrong: that the build
     *  service got its foreground start. The device log is the only proof that exists. */
    fun info(tag: String, message: String) {
        try {
            Log.i(tag, message)
        } catch (_: Throwable) {
        }
    }

    /**
     * For what is worth saying on every decode, which is nothing at all unless someone is looking.
     *
     * Two of these ran per gesture, and the second one is not free: building the message calls
     * `state()`. The message is a lambda so that an unwatched build does not pay for a string
     * nobody reads.
     *
     * Gated on the debug-mode *setting*, not the build type, because the person who needs these
     * lines is whoever turned that setting on to find out why a swipe did nothing.
     */
    fun debug(tag: String, message: () -> String) {
        if (!DebugFlags.DEBUG_ENABLED) return
        try {
            Log.d(tag, message())
        } catch (_: Throwable) {
        }
    }

    fun error(tag: String, message: String, t: Throwable? = null) {
        try {
            if (t == null) Log.e(tag, message) else Log.e(tag, message, t)
        } catch (_: Throwable) {
        }
    }
}
