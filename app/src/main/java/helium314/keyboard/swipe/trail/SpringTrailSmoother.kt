// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.swipe.trail

import kotlin.math.ceil
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Where the smoothed points go. A single method, so Java can pass a lambda.
 *
 * The coordinates are whole pixels and [elapsedMs] runs on the stroke's own clock — the same two
 * things upstream's `GestureStrokeDrawingPoints` wants, which is what the other end of this is.
 */
fun interface SmoothedPointSink {
    fun onSmoothedPoint(pointerId: Int, xPx: Int, yPx: Int, elapsedMs: Int)
}

/**
 * One spring per finger, and the bookkeeping around them.
 *
 * Touch events arrive every 8 to 16ms, sometimes much further apart when the thread is busy. Each
 * event is played into that finger's spring as a handful of small substeps rather than one large
 * one, for two reasons: a large step is where an explicit integrator goes unstable, and the
 * intermediate positions are points along the smoothed curve that the trail would otherwise not
 * have. The sampling downstream throws away the ones too close together, so emitting them costs
 * nothing that is drawn.
 *
 * A gap longer than [MAX_CATCHUP_SECONDS] is not chased in one event. The spring advances by that
 * much and the following events bring it the rest of the way, which bounds the work one event can
 * ask of the UI thread — the thing that cost the ribbon its accuracy.
 *
 * No Android here either: this is all measurable on the JVM, including two fingers at once and a
 * finger that starts a second word.
 */
class SpringTrailSmoother(private val stiffness: Float, private val dampingRatio: Float) {

    private class PointerState(stiffness: Float, dampingRatio: Float) {
        val filter = SpringFilter(stiffness, dampingRatio)
        var lastElapsedMs = 0
        var lastTargetX = 0
        var lastTargetY = 0
    }

    /** At most a handful of fingers, so a plain map — and no Android `SparseArray` to test around. */
    private val pointers = HashMap<Int, PointerState>()

    /**
     * A new gesture on this finger. The spring starts exactly on the down point with no velocity,
     * so nothing is ever drawn between where the last word ended and where this one begins.
     */
    fun onDown(pointerId: Int, xPx: Int, yPx: Int, elapsedMs: Int, sink: SmoothedPointSink) {
        val state = pointers.getOrPut(pointerId) { PointerState(stiffness, dampingRatio) }
        state.filter.reset(xPx.toFloat(), yPx.toFloat())
        state.lastElapsedMs = elapsedMs
        state.lastTargetX = xPx
        state.lastTargetY = yPx
        sink.onSmoothedPoint(pointerId, xPx, yPx, elapsedMs)
    }

    /**
     * The finger moved. Emits the spring's position after each substep, with the event's own clock
     * spread across them, so what is drawn ages at the rate it really happened even when the spring
     * itself was held back by [MAX_CATCHUP_SECONDS].
     *
     * A finger that has had no [onDown] emits nothing, and so does an event that neither moves the
     * clock forward nor moves the finger. An event that moves the finger without moving the clock
     * still gets one step: Android replays a batched event's historical points through the keyboard
     * with the *previous* coordinate and the current clock, so the real event that follows arrives
     * in the same millisecond carrying the new position. Dropping it would leave the spring chasing
     * a place the finger had already left, one whole event behind — on exactly the fast swipes
     * where events get batched.
     */
    fun onMove(pointerId: Int, xPx: Int, yPx: Int, elapsedMs: Int, sink: SmoothedPointSink) {
        val state = pointers[pointerId] ?: return
        val realDtMs = elapsedMs - state.lastElapsedMs
        val clockMovedOn = realDtMs > 0
        val fingerMovedOn = xPx != state.lastTargetX || yPx != state.lastTargetY
        if (!clockMovedOn && !fingerMovedOn) return
        state.lastTargetX = xPx
        state.lastTargetY = yPx

        val catchUpSeconds = if (clockMovedOn) {
            min(realDtMs / MILLIS_PER_SECOND, MAX_CATCHUP_SECONDS)
        } else {
            MAX_STEP_SECONDS
        }
        val substeps = ceil(catchUpSeconds / MAX_STEP_SECONDS).toInt().coerceAtLeast(1)
        val stepSeconds = catchUpSeconds / substeps
        val targetX = xPx.toFloat()
        val targetY = yPx.toFloat()

        for (i in 1..substeps) {
            state.filter.step(targetX, targetY, stepSeconds)
            sink.onSmoothedPoint(
                pointerId,
                state.filter.x.roundToInt(),
                state.filter.y.roundToInt(),
                // the clock is the real one, even where the spring was held back by the clamp
                if (clockMovedOn) state.lastElapsedMs + realDtMs * i / substeps
                else state.lastElapsedMs
            )
        }
        if (clockMovedOn) state.lastElapsedMs = elapsedMs
    }

    /** Drops every finger's spring. The keyboard is going away, or its memory is being reclaimed. */
    fun forgetAll() {
        pointers.clear()
    }

    companion object {
        /** Small enough that the integrator stays well inside its stable range at any stiffness used here. */
        const val MAX_STEP_SECONDS = 0.004f

        /** The most one event may advance the spring, so a stalled thread cannot hand it a huge step. */
        const val MAX_CATCHUP_SECONDS = 0.064f

        private const val MILLIS_PER_SECOND = 1000f
    }
}
