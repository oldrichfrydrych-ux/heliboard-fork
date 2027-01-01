// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.theming.motion

import android.content.Context
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import androidx.annotation.ColorInt
import androidx.core.graphics.ColorUtils
import helium314.keyboard.keyboard.Key
import helium314.keyboard.latin.common.ColorType
import helium314.keyboard.latin.common.Colors
import helium314.keyboard.latin.utils.brightenOrDarken
import helium314.keyboard.theming.ThemeContrast
import helium314.keyboard.theming.ThemeDrawables
import helium314.keyboard.theming.ThemeResolver

/**
 * The glow inside a key, centred where the finger came down.
 *
 * It has springs of its own. An entry of [KeyMotion] goes away as soon as the size settles, and the
 * light has to outlive it while it fades. Nothing here is created unless the theme asks for a light.
 */
class TouchLight(
    private val colors: Colors,
    private val strength: Float,
    private val driver: SpringDriver = MotionSprings.realDriver,
    private val onFrame: KeyInvalidator,
) {
    /** [x] and [y] are where the finger came down, from the key's top left corner. */
    private class Entry(val x: Float, val y: Float, val paint: Paint, val strength: Float) {
        var level = 0f
        var isPress = true
        var handle: Cancellable? = null
    }

    private val entries = LinkedHashMap<Key, Entry>()
    private val matrix = Matrix()
    private val outline = Outline()
    private val rect = Rect()
    private val rectF = RectF()

    var motion: Motion = Motion(MotionProfile.EXPRESSIVE, 1f, true)
        set(value) {
            field = value
            if (!value.enabled) clear()
        }

    /** How brightly [key] is lit, from 0 to 1 of what the theme asks for. */
    fun levelOf(key: Key): Float = entries[key]?.level ?: 0f

    fun press(key: Key, x: Float, y: Float) {
        if (!motion.enabled || key.isSpacer) return
        val previous = entries.remove(key)
        previous?.handle?.cancel()
        if (entries.count { it.value.isPress } >= KeyMotion.MAX_CONCURRENT) {
            val oldest = entries.entries.first { it.value.isPress }
            oldest.value.handle?.cancel()
            entries.remove(oldest.key)
            onFrame.invalidate(oldest.key)
        }
        val entry = Entry(
            x.coerceIn(0f, key.drawWidth.toFloat()), y.coerceIn(0f, key.height.toFloat()),
            paintFor(key), strengthOn(key),
        )
        entry.level = previous?.level ?: 0f
        entries[key] = entry
        start(key, entry, 1f, SpringRole.EFFECTS_FAST)
    }

    fun release(key: Key) {
        val entry = entries[key]?.takeIf { it.isPress } ?: return
        entry.isPress = false
        start(key, entry, 0f, SpringRole.EFFECTS_DEFAULT)
    }

    fun clear() {
        if (entries.isEmpty()) return
        val keys = entries.keys.toList()
        entries.values.forEach { it.handle?.cancel() }
        entries.clear()
        keys.forEach { onFrame.invalidate(it) }
    }

    private fun start(key: Key, entry: Entry, to: Float, role: SpringRole) {
        entry.handle?.cancel()
        entry.handle = driver.start(
            from = entry.level, to = to, spec = motion.spec(role), delayMs = 0L,
            minVisibleChange = MotionSprings.SCALE_UNIT,
            onValue = { entry.level = it.coerceIn(0f, 1f); onFrame.invalidate(key) },
            onEnd = {
                entry.level = to
                if (to == 0f) entries.remove(key)
                onFrame.invalidate(key)
            },
        )
    }

    /**
     * Lights [key] inside [shape], or inside the outline of [background] when it has no shape of its
     * own. The canvas is already shrunk to [scale] around the middle of the key, and the finger is
     * not, so the centre is moved the other way.
     */
    fun draw(canvas: Canvas, key: Key, scale: Float, background: Drawable, shape: Path?) {
        val entry = entries[key] ?: return
        val alpha = (255 * entry.level * entry.strength).toInt()
        if (alpha == 0) return
        val middleX = key.drawWidth / 2f
        val middleY = key.height / 2f
        matrix.setTranslate(middleX + (entry.x - middleX) / scale, middleY + (entry.y - middleY) / scale)
        entry.paint.shader.setLocalMatrix(matrix)
        entry.paint.alpha = alpha
        if (shape != null) {
            canvas.drawPath(shape, entry.paint)
            return
        }
        background.getOutline(outline)
        if (!outline.getRect(rect)) return
        rectF.set(rect)
        canvas.drawRoundRect(rectF, outline.radius, outline.radius, entry.paint)
    }

    private fun paintFor(key: Key): Paint {
        val color = lightOn(key)
        return Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                0f, 0f, RADIUS * key.height, ColorUtils.setAlphaComponent(color, 255),
                ColorUtils.setAlphaComponent(color, 0), Shader.TileMode.CLAMP
            )
        }
    }

    /** The gesture trail's colour; on Enter, which is filled with the accent, that of its icon. */
    @ColorInt private fun lightOn(key: Key): Int =
        colors.get(if (key.hasActionKeyBackground()) ColorType.ACTION_KEY_ICON else ColorType.GESTURE_TRAIL)

    private val strengths = HashMap<ColorType, Float>()

    private fun strengthOn(key: Key): Float {
        val ground = when {
            key.hasActionKeyBackground() -> ColorType.ACTION_KEY_BACKGROUND
            key.hasFunctionalBackground() -> ColorType.FUNCTIONAL_KEY_BACKGROUND
            key.backgroundType == Key.BACKGROUND_TYPE_SPACEBAR -> ColorType.SPACE_BAR_BACKGROUND
            else -> ColorType.KEY_BACKGROUND
        }
        return strengths.getOrPut(ground) {
            val resting = colors.get(ground)
            // the key is lit while it is pressed, and then it is filled with a shade of its own
            listOf(resting, brightenOrDarken(resting, true)).minOf { strengthOver(ground, it, lightOn(key)) }
        }
    }

    private fun strengthOver(ground: ColorType, @ColorInt background: Int, @ColorInt light: Int): Float {
        val onIt = when (ground) {
            ColorType.ACTION_KEY_BACKGROUND -> listOf(ColorType.ACTION_KEY_ICON to 3.0)
            ColorType.SPACE_BAR_BACKGROUND -> listOf(ColorType.SPACE_BAR_TEXT to ThemeContrast.MIN_RATIO)
            else -> listOf(ColorType.KEY_TEXT to ThemeContrast.MIN_RATIO, ColorType.KEY_HINT_TEXT to 3.0)
        }
        return onIt.minOf { (type, least) -> readable(strength, light, background, colors.get(type), least) }
    }

    companion object {
        /** In key heights. Lights a letter key whole and the spacebar only around the finger. */
        private const val RADIUS = 1.15f

        /** [wanted], or as much of it as leaves [text] readable right in the middle of the light. */
        fun readable(
            wanted: Float, @ColorInt light: Int, @ColorInt background: Int, @ColorInt text: Int, leastRatio: Double
        ): Float {
            val ground = ColorUtils.setAlphaComponent(background, 255)
            for (percent in (wanted.coerceIn(0f, 1f) * 100).toInt() downTo 1) {
                val lit = ColorUtils.blendARGB(ground, ColorUtils.setAlphaComponent(light, 255), percent / 100f)
                if (ThemeContrast.ratio(text, lit) >= leastRatio) return percent / 100f
            }
            return 0f
        }

        /** Null unless the active theme asks for a light and the style gives its keys a shape. */
        fun of(context: Context, colors: Colors, onFrame: KeyInvalidator): TouchLight? {
            if (!ThemeDrawables.supportsRadius(colors.themeStyle, colors.hasKeyBorders)) return null
            val strength = ThemeResolver.active(context)?.feedback?.lightStrength ?: return null
            return if (strength > 0f) TouchLight(colors, strength, onFrame = onFrame) else null
        }
    }
}
