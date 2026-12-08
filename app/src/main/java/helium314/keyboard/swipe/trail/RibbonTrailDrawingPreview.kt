// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.swipe.trail

import android.content.res.TypedArray
import android.graphics.Canvas
import android.graphics.Paint
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.SparseArray
import helium314.keyboard.keyboard.PointerTracker
import helium314.keyboard.keyboard.internal.AbstractDrawingPreview
import helium314.keyboard.latin.R
import helium314.keyboard.latin.common.ColorType
import helium314.keyboard.latin.common.ResizableIntArray
import helium314.keyboard.latin.settings.Settings

/**
 * Puts a [RibbonTrail] where HeliBoard's own gesture trail used to be.
 *
 * Deliberately thin. Everything that decides how the ribbon looks lives in [RibbonGeometry] and
 * [RibbonTrail], which are measured on the JVM; this class only reads the attributes, keeps one
 * trail per finger, and runs the redraw loop. That split is why it carries no unit test of its
 * own — a test here would need a real view tree and a real [PointerTracker] to say anything, and
 * would then assert little beyond "the method was called".
 *
 * Registering it in `MainKeyboardView` instead of `GestureTrailsDrawingPreview` is the whole
 * integration: upstream's three `GestureTrail*.java` files are not touched, so a later
 * `git merge upstream/main` has nothing of ours to conflict with.
 *
 * There is no offscreen bitmap. Upstream needs one because it accumulates its trail segment by
 * segment; a ribbon is recomputed whole every frame, so it paints straight onto the overlay — and
 * is therefore not confined to the quarter of a keyboard height that upstream's buffer allows
 * above the keys, which is what lets the band lift away at the end.
 */
class RibbonTrailDrawingPreview(mainKeyboardViewAttr: TypedArray) : AbstractDrawingPreview() {

    /**
     * Read once, here, exactly as `GestureTrailDrawingParams` does. `MainKeyboardView` is rebuilt
     * when the theme changes, so a cached colour never goes stale — and the ribbon's pale tail is
     * this one colour at a lower alpha rather than a second token, which is what keeps every
     * built-in preset and Material You working untouched.
     */
    private val colour = Settings.getValues().mColors.get(ColorType.GESTURE_TRAIL)

    private val lingerMs = Settings.getValues().mGestureTrailFadeoutDuration

    private val updateIntervalMs = mainKeyboardViewAttr.getInt(
        R.styleable.MainKeyboardView_gestureTrailUpdateInterval, DEFAULT_UPDATE_INTERVAL_MS
    ).toLong()

    private val densityDpToPx = mainKeyboardViewAttr.resources.displayMetrics.density

    private val states = SparseArray<TrailState>()
    private val paint = Paint()
    private val handler = Handler(Looper.getMainLooper())
    private val redraw = Runnable { invalidateDrawingView() }

    // drained on every call, so one set serves every finger
    private val sampleTimes = ResizableIntArray(SCRATCH_CAPACITY)
    private val sampleXs = ResizableIntArray(SCRATCH_CAPACITY)
    private val sampleYs = ResizableIntArray(SCRATCH_CAPACITY)
    private val sampleTypes = ResizableIntArray(SCRATCH_CAPACITY)

    /**
     * One finger's trail, plus the two things needed to put its samples on a clock.
     *
     * Sample times arrive as milliseconds since the gesture's first touch-down, so [timeBaseMs]
     * holds the `uptimeMillis` that corresponds to zero and "now" is the difference.
     */
    private class TrailState(val trail: RibbonTrail) {
        var strokeId = NO_STROKE
        var timeBaseMs = 0L
        var hasTimeBase = false
    }

    override fun setPreviewPosition(tracker: PointerTracker) {
        if (!isPreviewEnabled()) return
        val stroke = tracker.getGestureStrokeDrawingPoints()
        val state = stateFor(tracker.mPointerId)

        if (stroke.getGestureStrokeId() != state.strokeId) {
            // a fresh touch-down on the same finger: start over rather than drawing a straight
            // band from where the last stroke ended to where this one begins
            state.trail.clear()
            state.strokeId = stroke.getGestureStrokeId()
            state.hasTimeBase = false
        }

        sampleTimes.setLength(0)
        sampleXs.setLength(0)
        sampleYs.setLength(0)
        sampleTypes.setLength(0)
        stroke.appendPreviewStroke(sampleTimes, sampleXs, sampleYs, sampleTypes)

        val fresh = sampleTimes.getLength()
        if (fresh > 0) {
            if (!state.hasTimeBase) {
                state.timeBaseMs = tracker.getDownTime() - sampleTimes.get(0)
                state.hasTimeBase = true
            }
            for (i in 0 until fresh) {
                state.trail.addPoint(
                    sampleXs.get(i).toFloat(), sampleYs.get(i).toFloat(), sampleTimes.get(i)
                )
            }
        }
        invalidateDrawingView()
    }

    /** The finger left. Every trail starts its lift. */
    fun onGestureEnd() {
        for (i in 0 until states.size()) {
            val state = states.valueAt(i)
            if (state.hasTimeBase) state.trail.onGestureEnd(state.nowMs())
        }
        invalidateDrawingView()
    }

    override fun drawPreview(canvas: Canvas) {
        if (!isPreviewEnabled()) return
        var comeBack = false
        for (i in 0 until states.size()) {
            val state = states.valueAt(i)
            if (state.trail.draw(canvas, paint, colour, state.nowMs())) comeBack = true
        }
        if (comeBack) {
            handler.removeCallbacks(redraw)
            handler.postDelayed(redraw, updateIntervalMs)
        }
    }

    override fun onDeallocateMemory() {
        handler.removeCallbacks(redraw)
        for (i in 0 until states.size()) states.valueAt(i).trail.clear()
        states.clear()
    }

    private fun stateFor(pointerId: Int): TrailState {
        states.get(pointerId)?.let { return it }
        val state = TrailState(RibbonTrail(densityDpToPx, lingerMs))
        states.put(pointerId, state)
        return state
    }

    private fun TrailState.nowMs(): Int =
        if (hasTimeBase) (SystemClock.uptimeMillis() - timeBaseMs).toInt() else 0

    private companion object {
        const val NO_STROKE = -1
        const val DEFAULT_UPDATE_INTERVAL_MS = 20
        const val SCRATCH_CAPACITY = 64
    }
}
