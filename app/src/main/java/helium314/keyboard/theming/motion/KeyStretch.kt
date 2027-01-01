// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.theming.motion

import android.graphics.drawable.Drawable
import helium314.keyboard.keyboard.Key
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sign

/**
 * A key whose background is pulled after a finger sliding sideways over it: the spacebar while it
 * moves the cursor, and delete.
 *
 * A held key is shrunk to [MotionSpec.KEY_PRESS_SCALE], which leaves six hundredths of its width free
 * on either side. [LIMIT] is that much, so a stretched key never reaches over its neighbours.
 */
class KeyStretch(
    private val driver: SpringDriver = MotionSprings.realDriver,
    private val onFrame: KeyInvalidator,
) {
    private var key: Key? = null
    private var startedAt = 0
    private var direction = 1f
    /** In pixels. Below zero for a moment when the spring comes back. */
    private var amount = 0f
    private var handle: Cancellable? = null

    var motion: Motion = Motion(MotionProfile.EXPRESSIVE, 1f, true)

    /** How far [key] is stretched, below zero to the left. */
    fun offsetOf(key: Key): Float = if (key == this.key) amount * direction else 0f

    /** The finger on [key] is [distance] from where it came down. The stretch begins at the first
     *  call, or the threshold of the swipe would show as a jump. */
    fun move(key: Key, distance: Int) {
        if (!motion.enabled) return
        if (this.key != key || handle != null) {
            clear()
            this.key = key
            startedAt = distance
        }
        val pulled = distance - startedAt
        if (pulled != 0) direction = sign(pulled.toFloat())
        amount = stretch(abs(pulled).toFloat(), key.drawWidth.toFloat())
        onFrame.invalidate(key)
    }

    fun release(key: Key) {
        if (key != this.key || handle != null) return
        handle = driver.start(
            from = amount, to = 0f, spec = motion.spec(SpringRole.SPATIAL_FAST), delayMs = 0L,
            minVisibleChange = MotionSprings.PIXEL_UNIT,
            onValue = { amount = it; onFrame.invalidate(key) },
            onEnd = { clear() },
        )
    }

    fun clear() {
        handle?.cancel()
        handle = null
        amount = 0f
        val stretched = key ?: return
        key = null
        onFrame.invalidate(stretched)
    }

    /** Moves the one edge of [background] that follows the finger. The other one stays. */
    fun apply(key: Key, background: Drawable) {
        if (key != this.key || amount == 0f) return
        val bounds = background.bounds
        val by = amount.toInt()
        if (direction > 0) background.setBounds(bounds.left, bounds.top, bounds.right + by, bounds.bottom)
        else background.setBounds(bounds.left - by, bounds.top, bounds.right, bounds.bottom)
    }

    companion object {
        /** The most a key can stretch, as a share of its width. */
        const val LIMIT = (1f - MotionSpec.KEY_PRESS_SCALE) / 2f

        /** Grows with the distance, at first a third as fast as the finger, and never past the limit. */
        fun stretch(distance: Float, width: Float): Float {
            val limit = LIMIT * width
            return if (limit <= 0f) 0f else limit * (1f - exp(-distance / (3f * limit)))
        }
    }
}
