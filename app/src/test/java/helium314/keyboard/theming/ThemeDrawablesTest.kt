// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.theming

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import androidx.test.core.app.ApplicationProvider
import helium314.keyboard.keyboard.KeyboardTheme
import helium314.keyboard.latin.common.ColorType
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotSame
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
class ThemeDrawablesTest {
    private val context get() = ApplicationProvider.getApplicationContext<Context>()

    // Review Focus 5
    @Test fun onlyBorderedMaterialAndRoundedSupportRadius() {
        assertTrue(ThemeDrawables.supportsRadius(KeyboardTheme.STYLE_MATERIAL, true))
        assertTrue(ThemeDrawables.supportsRadius(KeyboardTheme.STYLE_ROUNDED, true))
        assertFalse(ThemeDrawables.supportsRadius(KeyboardTheme.STYLE_HOLO, true))
        assertFalse(ThemeDrawables.supportsRadius(KeyboardTheme.STYLE_MATERIAL, false))
        assertFalse(ThemeDrawables.supportsRadius(KeyboardTheme.STYLE_ROUNDED, false))
    }

    /** Holo's key backgrounds are 9-patch PNGs, which a [GradientDrawable] cannot reproduce. */
    @Test fun holoNeverSupportsRadiusEvenWithoutBorders() {
        assertFalse(ThemeDrawables.supportsRadius(KeyboardTheme.STYLE_HOLO, false))
    }

    /** The base must be white: colouring downstream is `setTintList` with
     *  [android.graphics.PorterDuff.Mode.MULTIPLY], so any other base tints to the wrong shade. */
    @Test fun builtDrawableIsStatefulAndWhiteBased() {
        val d = ThemeDrawables.roundedKeyBackground(12f, context)
        assertTrue(d.isStateful)
        val layer = d.current as GradientDrawable
        assertEquals(Color.WHITE, layer.color?.defaultColor)
    }

    @Test fun radiusIsAppliedInPixels() {
        val expected = 12f * context.resources.displayMetrics.density
        val d = ThemeDrawables.roundedKeyBackground(12f, context)
        assertEquals(expected, (d.current as GradientDrawable).cornerRadius, 0.01f)
    }

    @Test fun pressedStateDiffersFromDefault() {
        val d = ThemeDrawables.roundedKeyBackground(12f, context)
        d.state = intArrayOf(android.R.attr.state_pressed)
        val pressed = d.current
        d.state = intArrayOf()
        assertNotSame(pressed, d.current)
    }

    /** Upstream's selector maps a non-pressed `state_empty` to `@android:color/transparent`, so
     *  keys with no background must stay invisible rather than gain a white shape. */
    @Test fun emptyKeysStayTransparent() {
        val d = ThemeDrawables.roundedKeyBackground(12f, context)
        d.state = intArrayOf(android.R.attr.state_empty)
        assertEquals(Color.TRANSPARENT, (d.current as GradientDrawable).color?.defaultColor)
    }

    /** ...but a pressed empty key does show feedback, as it does upstream. */
    @Test fun pressedEmptyKeysAreVisible() {
        val d = ThemeDrawables.roundedKeyBackground(12f, context)
        d.state = intArrayOf(android.R.attr.state_empty, android.R.attr.state_pressed)
        assertEquals(Color.WHITE, (d.current as GradientDrawable).color?.defaultColor)
    }

    /** Every key background on the main keyboard, not just the letters. The action key is a
     *  500dp pill and the spacebar 10dp in the Rounded border style, so leaving them out gives
     *  20dp letters next to a pill Enter. */
    @Test fun radiusAppliesToEveryMainKeyboardKeyBackground() {
        assertTrue(ThemeDrawables.appliesTo(ColorType.KEY_BACKGROUND))
        assertTrue(ThemeDrawables.appliesTo(ColorType.FUNCTIONAL_KEY_BACKGROUND))
        assertTrue(ThemeDrawables.appliesTo(ColorType.ACTION_KEY_BACKGROUND))
        assertTrue(ThemeDrawables.appliesTo(ColorType.SPACE_BAR_BACKGROUND))
    }

    /** ...but not popup or suggestion surfaces, which keep their own radii in v1. */
    @Test fun radiusDoesNotApplyToPopupOrSuggestionSurfaces() {
        assertFalse(ThemeDrawables.appliesTo(ColorType.POPUP_KEYS_BACKGROUND))
        assertFalse(ThemeDrawables.appliesTo(ColorType.MORE_SUGGESTIONS_WORD_BACKGROUND))
        assertFalse(ThemeDrawables.appliesTo(ColorType.STRIP_BACKGROUND))
        assertFalse(ThemeDrawables.appliesTo(ColorType.ACTION_KEY_POPUP_KEYS_BACKGROUND))
    }

    @Test fun radiusOfZeroIsASquareShape() {
        val d = ThemeDrawables.roundedKeyBackground(0f, context)
        assertEquals(0f, (d.current as GradientDrawable).cornerRadius, 0.01f)
    }
}
