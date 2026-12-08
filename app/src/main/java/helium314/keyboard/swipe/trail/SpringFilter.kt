// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.swipe.trail

import kotlin.math.sqrt

/**
 * One pointer's position, pulled towards the finger by a damped spring.
 *
 * This is what makes the drawn trail look like SwiftKey's rather than like a polyline: the filter
 * lags slightly behind the raw samples, catches up, and in doing so rounds off the corners that a
 * finger actually turns. It knows nothing about Android, canvases or settings — the caller supplies
 * the clock and the target — which is what lets the lag below be measured on the JVM in pixels
 * instead of squinted at on a phone.
 *
 * Integration is semi-implicit (symplectic) Euler: the velocity is updated from the current
 * position, then the position from the *new* velocity. That ordering is what keeps it stable at the
 * step sizes [helium314.keyboard.swipe.trail.SpringTrailSmoother] feeds it. It damps somewhat
 * harder than the continuous [dampingRatio] suggests, so treat that number as a knob rather than as
 * a promise; the lag, which is measured, is the figure that holds.
 */
class SpringFilter(private val stiffness: Float, dampingRatio: Float) {

    /** For a unit mass, critical damping is 2*sqrt(k); the ratio scales it. */
    private val dampingCoefficient = 2f * dampingRatio * sqrt(stiffness)

    var x: Float = 0f
        private set
    var y: Float = 0f
        private set

    private var velocityX = 0f
    private var velocityY = 0f

    /** Puts the filter exactly on a point and stops it. A new gesture starts here. */
    fun reset(xPx: Float, yPx: Float) {
        x = xPx
        y = yPx
        velocityX = 0f
        velocityY = 0f
    }

    /**
     * Advances the spring by [dtSeconds] towards the point the finger is at. A step that does not
     * move time forward is a no-op, so a duplicate event in the same millisecond changes nothing.
     */
    fun step(targetXPx: Float, targetYPx: Float, dtSeconds: Float) {
        if (dtSeconds <= 0f) return
        velocityX += (stiffness * (targetXPx - x) - dampingCoefficient * velocityX) * dtSeconds
        velocityY += (stiffness * (targetYPx - y) - dampingCoefficient * velocityY) * dtSeconds
        x += velocityX * dtSeconds
        y += velocityY * dtSeconds
    }

    companion object {
        /**
         * Chosen from arithmetic, not from the prototype. The steady-state lag behind a finger
         * moving at speed v is `2*ratio/sqrt(stiffness) * v`. The prototype's 420 gives **22dp** of
         * lag at a realistic 300dp/s word swipe — over half a key, which is exactly the "feels
         * laggy and less accurate" the ribbon was reverted for. 1600 gives 11dp.
         */
        const val STIFFNESS = 1600f

        /** Slightly underdamped, so the filter reaches the finger sooner than a critical one. */
        const val DAMPING_RATIO = 0.75f

        /** For when animations are switched off on the device: approach the finger, never past it. */
        const val CRITICAL_DAMPING_RATIO = 1f

        /**
         * Paired with [CRITICAL_DAMPING_RATIO], and higher than [STIFFNESS] on purpose. Lag is
         * `2*ratio/sqrt(stiffness)`, so removing the overshoot by raising the ratio to 1 would
         * **increase** the lag — 13.8dp at a word swipe, past the ceiling — and hand the draggiest
         * trail of all to the person who asked for less motion. Raising the stiffness with it gives
         * 10dp and a 67ms settle: no overshoot, and snappier than the default rather than slower.
         */
        const val REDUCED_MOTION_STIFFNESS = 3600f
    }
}
