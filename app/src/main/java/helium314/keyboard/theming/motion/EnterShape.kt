// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.theming.motion

import android.graphics.Canvas
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.drawable.Drawable
import android.graphics.drawable.ShapeDrawable
import android.graphics.drawable.shapes.Shape
import android.view.inputmethod.EditorInfo
import helium314.keyboard.keyboard.Key
import helium314.keyboard.keyboard.Keyboard
import helium314.keyboard.keyboard.KeyboardId
import helium314.keyboard.latin.common.ColorType
import helium314.keyboard.latin.common.Colors
import helium314.keyboard.theming.ThemeDrawables
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The shape of Enter, which says what it will do.
 *
 * Every shape is described the same way, by how far its edge is from the middle in each direction.
 * That is enough for all four, and it makes turning one into another a matter of numbers, without a
 * library for it.
 */
enum class EnterShape {
    /** The theme's own corners, like any other key. Enter looks as it always did. */
    NEW_LINE,
    PILL,
    CIRCLE,
    /** A circle with [LOBES] soft teeth. */
    SCALLOPED;

    /** How far the edge is from the middle of a key of this size in the direction [angle], with 0 to
     *  the right and growing clockwise. [cornerPx] is the radius [NEW_LINE] has. */
    fun reach(angle: Double, width: Float, height: Float, cornerPx: Float): Float {
        val half = min(width, height) / 2f
        return when (this) {
            NEW_LINE -> reachOfRectangle(angle, width / 2f, height / 2f, cornerPx.coerceIn(0f, half))
            PILL -> reachOfRectangle(angle, width / 2f, height / 2f, half)
            CIRCLE -> half
            SCALLOPED -> half * (0.925f + 0.075f * cos(LOBES * (angle + PI / 2)).toFloat()) // a tooth on top
        }
    }

    private fun reachOfRectangle(angle: Double, halfWidth: Float, halfHeight: Float, corner: Float): Float {
        val x = abs(cos(angle)).toFloat()
        val y = abs(sin(angle)).toFloat()
        val straightX = halfWidth - corner // where the corner begins
        val straightY = halfHeight - corner
        if (x > 0f) (halfWidth / x).let { if (it * y <= straightY) return it }
        if (y > 0f) (halfHeight / y).let { if (it * x <= straightX) return it }
        val along = x * straightX + y * straightY
        return along + sqrt((along * along - straightX * straightX - straightY * straightY + corner * corner).coerceAtLeast(0f))
    }

    companion object {
        const val LOBES = 9

        /**
         * By what Enter does, not by its icon: with an unspecified action the icon shows a new line,
         * and yet an action is sent, see `InputLogic.handleNonFunctionalEvent`. Shift is left out on
         * purpose, or Enter would change its shape in the middle of typing.
         *
         * A word instead of an icon would not fit into a circle, and is white on nothing beside it.
         */
        fun of(imeAction: Int, internal: Boolean = false, hasWord: Boolean = false): EnterShape = when {
            internal -> PILL
            imeAction == EditorInfo.IME_ACTION_NONE -> NEW_LINE
            hasWord -> PILL
            imeAction == EditorInfo.IME_ACTION_SEARCH || imeAction == EditorInfo.IME_ACTION_GO -> CIRCLE
            imeAction == EditorInfo.IME_ACTION_SEND -> SCALLOPED
            else -> PILL
        }

        fun of(id: KeyboardId, enter: Key): EnterShape =
            of(id.imeAction, id.internalAction != null, enter.label != null)
    }
}

/**
 * Draws Enter in its [EnterShape], and turns one shape into the next when the field changes.
 *
 * A new field means a new keyboard, and [KeyMotion] forgets everything then. So this keeps its own
 * state, and a key of the last keyboard is never asked for.
 */
class EnterKey private constructor(
    colors: Colors,
    private val driver: SpringDriver,
    private val onFrame: KeyInvalidator,
) {
    private val path = Path()
    private val reaches = FloatArray(STEPS)
    private val drawable = ShapeDrawable(object : Shape() {
        override fun draw(canvas: Canvas, paint: Paint) = canvas.drawPath(path, paint)
    }).apply {
        paint.color = android.graphics.Color.WHITE // tinted like every other key, see ThemeDrawables
        colors.setColor(this, ColorType.ACTION_KEY_BACKGROUND)
    }
    private val outline = Outline()

    private var key: Key? = null
    private var shape: EnterShape? = null
    /** What the shape grows out of, and how far it is, from 0 to 1. Null when it is not changing. */
    private var from: FloatArray? = null
    private var progress = 1f
    private var handle: Cancellable? = null
    private var width = 0
    private var height = 0
    private var corner = 0f
    /** Whether [reaches] and [path] are those of the present shape. Every key is drawn in every frame,
     *  and nearly always nothing has changed. */
    private var upToDate = false

    /** [visible] is whether the last keyboard could be seen, so that there is something to change. */
    fun setKeyboard(keyboard: Keyboard, motion: Motion, visible: Boolean) {
        val enter = keyboard.sortedKeys.firstOrNull { it.hasActionKeyBackground() }
        key = enter
        if (enter == null) return
        val next = EnterShape.of(keyboard.mId, enter)
        val last = shape
        shape = next
        if (last != next) upToDate = false
        if (!visible || !motion.enabled || last == null || width == 0) {
            if (last != next || !visible) settle()
            return
        }
        if (last == next) return
        handle?.cancel()
        from = reaches.copyOf()
        progress = 0f
        handle = driver.start(
            from = 0f, to = 1f, spec = motion.spec(SpringRole.SPATIAL_DEFAULT), delayMs = 0L,
            minVisibleChange = MotionSprings.SCALE_UNIT,
            onValue = { progress = it; upToDate = false; repaint() },
            onEnd = { settle(); repaint() },
        )
    }

    fun clear() = settle()

    private fun settle() {
        handle?.cancel()
        handle = null
        if (from != null) upToDate = false
        from = null
        progress = 1f
    }

    private fun repaint() {
        key?.let { onFrame.invalidate(it) }
    }

    /** What to draw [key] with instead of [resting], or null when it looks as it always did. */
    fun background(key: Key, resting: Drawable): Drawable? {
        val shape = shape ?: return null
        if (!key.hasActionKeyBackground()) return null
        if (key.drawWidth != width || key.height != height) {
            settle() // another keyboard height or orientation, there is nothing to grow out of
            width = key.drawWidth
            height = key.height
            resting.setBounds(0, 0, width, height)
            resting.getOutline(outline)
            corner = outline.radius.coerceAtLeast(0f) // negative when it is not a rounded rectangle
            upToDate = false
        }
        if (!upToDate) outlineOf(shape)
        if (shape == EnterShape.NEW_LINE && from == null) return null
        drawable.state = resting.state
        return drawable
    }

    private fun outlineOf(shape: EnterShape) {
        val from = from
        for (i in 0 until STEPS) {
            val target = shape.reach(angle(i), width.toFloat(), height.toFloat(), corner)
            reaches[i] = if (from == null) target else from[i] + (target - from[i]) * progress
        }
        path.rewind()
        for (i in 0 until STEPS) {
            val x = width / 2f + reaches[i] * cos(angle(i)).toFloat()
            val y = height / 2f + reaches[i] * sin(angle(i)).toFloat()
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        upToDate = true
    }

    /** The shape [background] was drawn in, or null when it is not one of these. */
    fun pathOf(background: Drawable): Path? = path.takeIf { background === drawable }

    companion object {
        /** One point for every two degrees. On a key of a hand's width nobody can see the corners. */
        private const val STEPS = 180
        private fun angle(step: Int) = step * 2 * PI / STEPS

        /** Null for a style whose Enter has no shape that could change. */
        fun of(colors: Colors, onFrame: KeyInvalidator, driver: SpringDriver = MotionSprings.realDriver): EnterKey? =
            if (ThemeDrawables.supportsRadius(colors.themeStyle, colors.hasKeyBorders)) EnterKey(colors, driver, onFrame)
            else null
    }
}
