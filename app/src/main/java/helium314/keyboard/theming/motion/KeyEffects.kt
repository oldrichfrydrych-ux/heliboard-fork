// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.theming.motion

import android.content.Context
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import helium314.keyboard.keyboard.Key
import helium314.keyboard.keyboard.Keyboard
import helium314.keyboard.keyboard.KeyboardActionListener
import helium314.keyboard.latin.common.Colors
import helium314.keyboard.latin.common.Constants
import helium314.keyboard.latin.settings.Settings

/**
 * What the keys of the main keyboard do beyond shrinking under the finger.
 *
 * It is one object so that `KeyboardView`, which is upstream's, has one thing to ask.
 */
class KeyEffects(context: Context, colors: Colors, onFrame: KeyInvalidator) {
    private val movingBackgrounds = MovingKeyBackgrounds.of(context, colors)
    private val light = TouchLight.of(context, colors, onFrame)
    private val enter = EnterKey.of(colors, onFrame)
    private val stretch = KeyStretch(onFrame = onFrame)

    /** To be called for every new keyboard, whose keys are not those of the last one. [visible] is
     *  whether the last one was on screen. */
    fun setKeyboard(keyboard: Keyboard, motion: Motion, visible: Boolean) {
        light?.clear()
        light?.motion = motion
        stretch.clear()
        stretch.motion = motion
        enter?.setKeyboard(keyboard, motion, visible)
    }

    /** [x] and [y] are in the keyboard's coordinates, as the pointer has them. */
    fun press(key: Key, x: Int, y: Int) {
        light?.press(key, (x - key.drawX).toFloat(), (y - key.y).toFloat())
    }

    /** A swipe over the spacebar or delete is [distance] away from where it began. */
    fun swipe(key: Key, distance: Int) {
        // the spacebar has other swipes, and those happen once instead of following the finger
        if (key.code == Constants.CODE_SPACE
            && Settings.getValues().mSpaceSwipeHorizontal != KeyboardActionListener.SwipeAction.MOVE_CURSOR) return
        stretch.move(key, distance)
    }

    fun release(key: Key) {
        light?.release(key)
        stretch.release(key)
    }

    fun clear() {
        light?.clear()
        stretch.clear()
        enter?.clear()
    }

    /** The background to draw [key] with at [scale], where at rest it would be [resting]. */
    fun background(key: Key, scale: Float, resting: Drawable): Drawable =
        enter?.background(key, resting)
            ?: if (scale != 1f && movingBackgrounds != null) movingBackgrounds.select(key, scale) else resting

    /** Called with [background] placed and about to be drawn. */
    fun place(key: Key, background: Drawable) = stretch.apply(key, background)

    /** Called with [background] just drawn, and the canvas still where it was drawn. */
    fun drawOver(canvas: Canvas, key: Key, scale: Float, background: Drawable) {
        light?.draw(canvas, key, scale, background, enter?.pathOf(background))
    }
}
