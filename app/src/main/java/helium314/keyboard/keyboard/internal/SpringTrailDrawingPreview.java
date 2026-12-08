/*
 * Copyright (C) 2026 The Tactus keyboard contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package helium314.keyboard.keyboard.internal;

import android.content.Context;
import android.content.res.TypedArray;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.Rect;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.SparseArray;

import androidx.annotation.NonNull;

import helium314.keyboard.keyboard.PointerTracker;
import helium314.keyboard.latin.common.CoordinateUtils;
import helium314.keyboard.swipe.trail.SmoothedPointSink;
import helium314.keyboard.swipe.trail.SpringFilter;
import helium314.keyboard.swipe.trail.SpringTrailSmoother;

/**
 * Draws the gesture trail from spring-smoothed samples instead of the raw ones.
 * <p>
 * The drawing here is upstream's, not ours. A damped spring sits between {@link PointerTracker} and
 * a <em>synthetic</em> {@link GestureStrokeDrawingPoints}, which an ordinary
 * {@link GestureTrailDrawingPoints} then renders with its own width curve, fade and Hermite
 * interpolation. That is the whole idea: the path is smoothed before anything is drawn, so the
 * per-frame cost stays upstream's — already tuned for years on low-end phones — rather than ours.
 * The ribbon that preceded this drew its own band every frame and the keyboard felt slower for it.
 * <p>
 * This class lives in upstream's package because {@link GestureTrailDrawingPoints} and
 * {@link GestureTrailDrawingParams} are package-private, and it mirrors
 * {@link GestureTrailsDrawingPreview} — which is {@code final}, so it cannot be subclassed — for
 * everything about the offscreen buffer and the dirty rectangle. No upstream file is modified.
 */
public final class SpringTrailDrawingPreview extends AbstractDrawingPreview implements Runnable {

    /**
     * A tracker's stroke id is 0 until its first down and then counts up, so 0 means "this finger
     * has never started a gesture". Matching it here keeps a finger that merely rested on the
     * keyboard and lifted during someone else's swipe — {@code sInGesture} is static, so
     * {@code onUpEventInternal} tells us about that one too — from planting a lone point and
     * holding the redraw timer open for the whole linger.
     */
    private static final int NO_STROKE = 0;

    /** One finger: its smoothed stroke, the trail drawn from it, and where it came from. */
    private static final class PointerState {
        final GestureStrokeDrawingPoints mStroke;
        final GestureTrailDrawingPoints mTrail = new GestureTrailDrawingPoints();
        /** Feeds this pointer's own stroke, so the sink never has to look a pointer up. */
        final SmoothedPointSink mSink;
        int mLastTrackerStrokeId = NO_STROKE;

        PointerState(final GestureStrokeDrawingParams strokeParams) {
            final GestureStrokeDrawingPoints stroke = new GestureStrokeDrawingPoints(strokeParams);
            mStroke = stroke;
            mSink = (pointerId, xPx, yPx, elapsedMs) -> stroke.onMoveEvent(xPx, yPx, elapsedMs);
        }
    }

    private final SparseArray<PointerState> mPointerStates = new SparseArray<>();
    private final GestureTrailDrawingParams mDrawingParams;
    private final GestureStrokeDrawingParams mStrokeParams;
    private final SpringTrailSmoother mSmoother;
    private final Paint mGesturePaint;
    private final int[] mLastCoords = CoordinateUtils.newInstance();
    private final int[] mDownCoords = CoordinateUtils.newInstance();

    private int mOffscreenWidth;
    private int mOffscreenHeight;
    private int mOffscreenOffsetY;
    private Bitmap mOffscreenBuffer;
    private final Canvas mOffscreenCanvas = new Canvas();
    private final Rect mOffscreenSrcRect = new Rect();
    private final Rect mDirtyRect = new Rect();
    private final Rect mGestureTrailBoundsRect = new Rect(); // per trail

    private final Handler mDrawingHandler = new Handler(Looper.getMainLooper());

    public SpringTrailDrawingPreview(final Context context,
            final TypedArray mainKeyboardViewAttr) {
        mDrawingParams = new GestureTrailDrawingParams(mainKeyboardViewAttr);
        mStrokeParams = new GestureStrokeDrawingParams(mainKeyboardViewAttr);
        // When the person has switched animations off on the device, the spring must not overshoot.
        // Note: `Settings` unqualified means helium314.keyboard.latin.settings.Settings here.
        final float animatorScale = android.provider.Settings.Global.getFloat(
                context.getContentResolver(),
                android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1.0f);
        final boolean reducedMotion = (animatorScale == 0.0f);
        mSmoother = new SpringTrailSmoother(
                reducedMotion ? SpringFilter.REDUCED_MOTION_STIFFNESS : SpringFilter.STIFFNESS,
                reducedMotion ? SpringFilter.CRITICAL_DAMPING_RATIO : SpringFilter.DAMPING_RATIO);
        final Paint gesturePaint = new Paint();
        gesturePaint.setAntiAlias(true);
        gesturePaint.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.SRC));
        mGesturePaint = gesturePaint;
    }

    @Override
    public void setKeyboardViewGeometry(@NonNull final int[] originCoords, final int width,
            final int height) {
        super.setKeyboardViewGeometry(originCoords, width, height);
        mOffscreenOffsetY = (int)(height
                * GestureStrokeRecognitionPoints.EXTRA_GESTURE_TRAIL_AREA_ABOVE_KEYBOARD_RATIO);
        mOffscreenWidth = width;
        mOffscreenHeight = mOffscreenOffsetY + height;
    }

    @Override
    public void onDeallocateMemory() {
        freeOffscreenBuffer();
        // The keyboard is going away, so the springs and the half-drawn strokes go with it: a spring
        // kept without its stroke, or the other way round, would resume a gesture that is over.
        mSmoother.forgetAll();
        synchronized (mPointerStates) {
            mPointerStates.clear();
        }
    }

    private void freeOffscreenBuffer() {
        mOffscreenCanvas.setBitmap(null);
        mOffscreenCanvas.setMatrix(null);
        if (mOffscreenBuffer != null) {
            mOffscreenBuffer.recycle();
            mOffscreenBuffer = null;
        }
    }

    private void mayAllocateOffscreenBuffer() {
        if (mOffscreenBuffer != null && mOffscreenBuffer.getWidth() == mOffscreenWidth
                && mOffscreenBuffer.getHeight() == mOffscreenHeight) {
            return;
        }
        freeOffscreenBuffer();
        mOffscreenBuffer = Bitmap.createBitmap(
                mOffscreenWidth, mOffscreenHeight, Bitmap.Config.ARGB_8888);
        mOffscreenCanvas.setBitmap(mOffscreenBuffer);
        mOffscreenCanvas.translate(0, mOffscreenOffsetY);
    }

    private boolean drawGestureTrails(final Canvas offscreenCanvas, final Paint paint,
            final Rect dirtyRect) {
        // Clear previous dirty rectangle.
        if (!dirtyRect.isEmpty()) {
            paint.setColor(Color.TRANSPARENT);
            paint.setStyle(Paint.Style.FILL);
            offscreenCanvas.drawRect(dirtyRect, paint);
        }
        dirtyRect.setEmpty();
        boolean needsUpdatingGestureTrail = false;
        synchronized (mPointerStates) {
            final int statesCount = mPointerStates.size();
            for (int index = 0; index < statesCount; index++) {
                final GestureTrailDrawingPoints trail = mPointerStates.valueAt(index).mTrail;
                needsUpdatingGestureTrail |= trail.drawGestureTrail(offscreenCanvas, paint,
                        mGestureTrailBoundsRect, mDrawingParams);
                // mGestureTrailBoundsRect now holds the bounding box of this trail.
                dirtyRect.union(mGestureTrailBoundsRect);
            }
        }
        return needsUpdatingGestureTrail;
    }

    @Override
    public void run() {
        invalidateDrawingView();
    }

    @Override
    public void drawPreview(@NonNull final Canvas canvas) {
        if (!isPreviewEnabled()) {
            return;
        }
        mayAllocateOffscreenBuffer();
        final boolean needsUpdatingGestureTrail = drawGestureTrails(
                mOffscreenCanvas, mGesturePaint, mDirtyRect);
        if (needsUpdatingGestureTrail) {
            mDrawingHandler.removeCallbacks(this);
            mDrawingHandler.postDelayed(this, mDrawingParams.mUpdateInterval);
        }
        // Transfer offscreen buffer to screen.
        if (!mDirtyRect.isEmpty()) {
            mOffscreenSrcRect.set(mDirtyRect);
            mOffscreenSrcRect.offset(0, mOffscreenOffsetY);
            canvas.drawBitmap(mOffscreenBuffer, mOffscreenSrcRect, mDirtyRect, null);
            // Note: Defer clearing the dirty rectangle here because we will get cleared
            // rectangle on the canvas.
        }
    }

    @Override
    public void setPreviewPosition(@NonNull final PointerTracker tracker) {
        if (!isPreviewEnabled()) {
            return;
        }
        // The tracker bumps its own stroke id on every down, which is how a new gesture is spotted
        // without asking PointerTracker for anything it does not already expose.
        final int trackerStrokeId = tracker.getGestureStrokeDrawingPoints().getGestureStrokeId();
        if (trackerStrokeId == NO_STROKE) {
            return;
        }

        final int pointerId = tracker.mPointerId;
        PointerState state;
        synchronized (mPointerStates) {
            state = mPointerStates.get(pointerId);
            if (state == null) {
                state = new PointerState(mStrokeParams);
                mPointerStates.put(pointerId, state);
            }
        }

        tracker.getLastCoordinates(mLastCoords);
        final long downTime = tracker.getDownTime();
        // This pointer's own down is the time base, for the samples and for addStroke alike.
        final int elapsedMs = (int)(SystemClock.uptimeMillis() - downTime);

        if (trackerStrokeId != state.mLastTrackerStrokeId) {
            state.mLastTrackerStrokeId = trackerStrokeId;
            // We are never told about the down event: PointerTracker only starts showing a trail
            // once it has recognised a gesture, tens of milliseconds later. So the stroke is seeded
            // from the real down point at elapsed zero, which does two things. It makes the trail
            // begin under the finger instead of a key's travel in, and it keeps addStroke's time
            // base honest — that reads `downTime - eventTimes[0]`, so a first sample stamped later
            // than the down would age every point in the trail by the difference, drawing it
            // thinner, fainter and shorter than it should be, and at the shortest fadeout setting
            // not at all.
            // Resetting the synthetic stroke also bumps its own id, which is what tells addStroke
            // to age the previous gesture's points out instead of joining them to this one.
            tracker.getDownCoordinates(mDownCoords);
            final int downX = CoordinateUtils.x(mDownCoords);
            final int downY = CoordinateUtils.y(mDownCoords);
            state.mStroke.onDownEvent(downX, downY, 0);
            mSmoother.onDown(pointerId, downX, downY, 0, DISCARD);
        }
        // Always: right after a down this carries the spring from the down point up to where the
        // finger has got to by now.
        mSmoother.onMove(pointerId, CoordinateUtils.x(mLastCoords), CoordinateUtils.y(mLastCoords),
                elapsedMs, state.mSink);

        state.mTrail.addStroke(state.mStroke, downTime);

        // TODO: Should narrow the invalidate region.
        invalidateDrawingView();
    }

    /**
     * The down point is given to the synthetic stroke directly by {@code onDownEvent}, so the one
     * the smoother echoes back would be a duplicate.
     */
    private static final SmoothedPointSink DISCARD = (pointerId, xPx, yPx, elapsedMs) -> { };
}
