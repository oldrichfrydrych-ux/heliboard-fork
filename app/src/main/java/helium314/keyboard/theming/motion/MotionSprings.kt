// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.theming.motion

import android.os.Handler
import android.os.Looper
import android.view.View
import androidx.dynamicanimation.animation.DynamicAnimation
import androidx.dynamicanimation.animation.FloatValueHolder
import androidx.dynamicanimation.animation.SpringAnimation
import androidx.dynamicanimation.animation.SpringForce
import java.util.WeakHashMap

/** A handle that stops something that was started. */
fun interface Cancellable {
    fun cancel()
}

/**
 * Starts a spring on a bare float and reports every frame.
 *
 * This exists as an interface so the canvas side can be tested without a frame clock: the real
 * one below runs `androidx.dynamicanimation`, and [KeyMotion]'s tests pass a fake that records the
 * calls and drives the values by hand. The spring maths is the library's contract and is not
 * tested here.
 */
fun interface SpringDriver {
    /**
     * [delayMs] is how long to wait before the spring starts — a stagger step, not part of the
     * spring. Cancelling before it fires must stop it from firing.
     *
     * [minVisibleChange] is the smallest change in the animated quantity that a person could see,
     * and it is not optional: `dynamicanimation` derives the spring's equilibrium thresholds from
     * it, so a quantity measured in units smaller than it is considered settled before it has
     * moved. Use [MotionSprings.SCALE_UNIT] for a scale factor and [MotionSprings.PIXEL_UNIT] for
     * a distance.
     */
    fun start(
        from: Float,
        to: Float,
        spec: SpringSpec,
        delayMs: Long,
        minVisibleChange: Float,
        onValue: (Float) -> Unit,
        onEnd: () -> Unit,
    ): Cancellable
}

/**
 * The spring layer: it turns a [SpringSpec] into something that actually moves.
 *
 * Everything a view-backed surface needs is here, so a hook at an upstream call site is one line.
 */
object MotionSprings {
    /**
     * What a view currently has in flight.
     *
     * `androidx.dynamicanimation` keeps no registry of the animations running on a view, and the
     * callers that matter — the key preview choreographer handing a view back to its free list,
     * the suggestion strip rebuilding its chips on every keystroke — need to stop whatever that
     * view was doing without holding a handle themselves. A delayed start that has not fired yet
     * has to be stoppable too, which is why the pending runnables are tracked alongside.
     *
     * Weakly *keyed*, but the entry's own animations reference the view, so the key stays
     * reachable until the entry is dropped — which every spring does when it ends, and
     * [cancelAndReset] does on demand. The one path that does not self-clear is a delayed start
     * posted on a view that detaches before the post fires: `HandlerActionQueue` drops it, so the
     * animation never ends and the entry holds the view until something calls [cancelAndReset].
     */
    private class InFlight {
        val animations = mutableListOf<SpringAnimation>()
        val pending = mutableListOf<Runnable>()
    }

    private val inFlight = WeakHashMap<View, InFlight>()

    /** For [realDriver]'s staggered starts, which have no view to post on. */
    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }

    /** A [SpringForce] carrying this spec's character. The caller sets the final position. */
    fun springForce(spec: SpringSpec): SpringForce = SpringForce().apply {
        dampingRatio = spec.dampingRatio
        stiffness = spec.stiffness
    }

    /**
     * The real driver.
     *
     * [onEnd] fires only when the spring settled on its own. A cancelled spring is cancelled by
     * somebody who is already cleaning up after it, and calling back into that cleanup from here
     * would re-enter it.
     */
    /** The visible-change unit for a scale factor, as `dynamicanimation` defines it. A scale
     *  spring that keeps the library's `FloatValueHolder` default of one *pixel* is treated as
     *  settled the moment it starts, because it never travels a whole unit. */
    const val SCALE_UNIT = DynamicAnimation.MIN_VISIBLE_CHANGE_SCALE

    /** The visible-change unit for a distance in pixels. */
    const val PIXEL_UNIT = DynamicAnimation.MIN_VISIBLE_CHANGE_PIXELS

    /** A spring over a scale factor, carrying the right visible-change unit. Exposed so a test can
     *  check that unit against the distance a press actually travels. */
    fun scaleSpring(from: Float, to: Float, spec: SpringSpec): SpringAnimation =
        SpringAnimation(FloatValueHolder(from)).apply {
            spring = springForce(spec).apply { finalPosition = to }
            minimumVisibleChange = SCALE_UNIT
        }

    val realDriver = SpringDriver { from, to, spec, delayMs, minVisibleChange, onValue, onEnd ->
        val animation = SpringAnimation(FloatValueHolder(from))
        animation.spring = springForce(spec).apply { finalPosition = to }
        animation.minimumVisibleChange = minVisibleChange
        animation.addUpdateListener { _, value, _ -> onValue(value) }
        animation.addEndListener { _, canceled, _, _ -> if (!canceled) onEnd() }
        if (delayMs <= 0L) {
            animation.start()
            Cancellable { animation.cancel() }
        } else {
            val start = Runnable { animation.start() }
            mainHandler.postDelayed(start, delayMs)
            Cancellable {
                mainHandler.removeCallbacks(start)
                animation.cancel()
            }
        }
    }

    /** The delay before each of [count] siblings starts, one step apart until the cap. */
    fun staggerDelays(count: Int, motion: Motion): List<Long> = List(count) { motion.staggerMs(it) }

    /** Springs one view property to [target]. A [delayMs] start is posted on the view and can be
     *  stopped by [cancelAndReset] like a running spring. */
    fun springTo(
        view: View,
        property: DynamicAnimation.ViewProperty,
        target: Float,
        spec: SpringSpec,
        delayMs: Long = 0L,
    ) {
        val animation = SpringAnimation(view, property)
        animation.spring = springForce(spec).apply { finalPosition = target }
        val entry = inFlight.getOrPut(view) { InFlight() }
        entry.animations.add(animation)
        animation.addEndListener { _, _, _, _ -> inFlight[view]?.animations?.remove(animation) }
        if (delayMs <= 0L) {
            animation.start()
        } else {
            // an object expression, not a lambda, so `this` is the runnable itself
            val start = object : Runnable {
                override fun run() {
                    inFlight[view]?.pending?.remove(this)
                    animation.start()
                }
            }
            entry.pending.add(start)
            view.postDelayed(start, delayMs)
        }
    }

    /**
     * Brings a view in from an offset state: whichever of scale, vertical and horizontal offset is
     * given is set immediately, alpha goes to zero, and all of them spring to rest.
     *
     * [spatial] and [effects] name the springs, because the design gives different surfaces
     * different ones — the letter bubble is fast, everything else is default — and a helper that
     * guessed would make that undecidable at the call site.
     */
    fun springIn(
        view: View,
        motion: Motion,
        fromScale: Float? = null,
        fromTranslationY: Float? = null,
        fromTranslationX: Float? = null,
        delayMs: Long = 0L,
        spatial: SpringRole = SpringRole.SPATIAL_DEFAULT,
        effects: SpringRole = SpringRole.EFFECTS_DEFAULT,
    ) {
        if (!motion.enabled) return
        val spatialSpec = motion.spec(spatial)
        val effectsSpec = motion.spec(effects)
        fromScale?.let {
            view.scaleX = it
            view.scaleY = it
            springTo(view, DynamicAnimation.SCALE_X, 1f, spatialSpec, delayMs)
            springTo(view, DynamicAnimation.SCALE_Y, 1f, spatialSpec, delayMs)
        }
        fromTranslationY?.let {
            view.translationY = it
            springTo(view, DynamicAnimation.TRANSLATION_Y, 0f, spatialSpec, delayMs)
        }
        fromTranslationX?.let {
            view.translationX = it
            springTo(view, DynamicAnimation.TRANSLATION_X, 0f, spatialSpec, delayMs)
        }
        view.alpha = 0f
        springTo(view, DynamicAnimation.ALPHA, 1f, effectsSpec, delayMs)
    }

    /** Takes a view out to [toScale] and [toTranslationY] with alpha to zero, then calls [onEnd]
     *  once — the caller's cue to hide or recycle it. With motion off, [onEnd] runs straight away
     *  so the caller's bookkeeping still happens. */
    fun springOut(
        view: View,
        motion: Motion,
        toScale: Float,
        toTranslationY: Float = 0f,
        spatial: SpringRole = SpringRole.SPATIAL_DEFAULT,
        effects: SpringRole = SpringRole.EFFECTS_DEFAULT,
        onEnd: () -> Unit,
    ) {
        if (!motion.enabled) {
            onEnd()
            return
        }
        val spatialSpec = motion.spec(spatial)
        springTo(view, DynamicAnimation.SCALE_X, toScale, spatialSpec)
        springTo(view, DynamicAnimation.SCALE_Y, toScale, spatialSpec)
        springTo(view, DynamicAnimation.TRANSLATION_Y, toTranslationY, spatialSpec)
        // alpha is the one that decides when it is gone, so it carries the callback
        val alpha = SpringAnimation(view, DynamicAnimation.ALPHA)
        alpha.spring = springForce(motion.spec(effects)).apply { finalPosition = 0f }
        val entry = inFlight.getOrPut(view) { InFlight() }
        entry.animations.add(alpha)
        alpha.addEndListener { _, canceled, _, _ ->
            inFlight[view]?.animations?.remove(alpha)
            if (!canceled) onEnd()
        }
        alpha.start()
    }

    /** Stops whatever this view has in flight, pending delayed starts included, and puts its
     *  animated properties back to rest. Only for a view the layout positions -- one placed with
     *  [View.setX] or [View.setY] needs [cancelAndResetKeepingPosition] instead. */
    fun cancelAndReset(view: View) {
        cancelInFlight(view)
        view.scaleX = 1f
        view.scaleY = 1f
        view.alpha = 1f
        view.translationX = 0f
        view.translationY = 0f
    }

    /**
     * The same, for a view whose position *is* its translation.
     *
     * [View.setX] and [View.setY] write translation, and that is how the popup panels place their
     * container over the keyboard. Resetting translation on one of those does not put it back to
     * rest, it drops it at the top-left corner of its parent -- for the accent panel, the top of
     * the screen. A caller that animates translation on such a view would have to settle that
     * itself; none does.
     */
    fun cancelAndResetKeepingPosition(view: View) {
        cancelInFlight(view)
        view.scaleX = 1f
        view.scaleY = 1f
        view.alpha = 1f
    }

    private fun cancelInFlight(view: View) {
        inFlight.remove(view)?.let { entry ->
            entry.pending.forEach { view.removeCallbacks(it) }
            entry.animations.toList().forEach { it.cancel() }
        }
    }
}
