// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.theming.motion

import android.content.Context
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import helium314.keyboard.keyboard.Key
import helium314.keyboard.latin.common.Colors

/**
 * What a key of the main keyboard does under the finger beyond shrinking.
 *
 * It is one object so that `KeyboardView`, which is upstream's, has one thing to ask.
 */
class KeyEffects(context: Context, colors: Colors, onFrame: KeyInvalidator) {
    private val movingBackgrounds = MovingKeyBackgrounds.of(context, colors)
    private val light = TouchLight.of(context, colors, onFrame)

    /** To be called for every new keyboard, whose keys are not those of the last one. */
    fun setMotion(motion: Motion) {
        light?.clear()
        light?.motion = motion
    }

    /** [x] and [y] are in the keyboard's coordinates, as the pointer has them. */
    fun press(key: Key, x: Int, y: Int) {
        light?.press(key, (x - key.drawX).toFloat(), (y - key.y).toFloat())
    }

    fun release(key: Key) {
        light?.release(key)
    }

    fun clear() {
        light?.clear()
    }

    /** The background to draw [key] with at [scale], where at rest it would be [resting]. */
    fun background(key: Key, scale: Float, resting: Drawable): Drawable =
        if (scale != 1f && movingBackgrounds != null) movingBackgrounds.select(key, scale) else resting

    /** Called with [background] just drawn, and the canvas still where it was drawn. */
    fun drawOver(canvas: Canvas, key: Key, scale: Float, background: Drawable) {
        light?.draw(canvas, key, scale, background, null)
    }
}
