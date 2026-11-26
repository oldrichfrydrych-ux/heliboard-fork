// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.theming

import android.graphics.Color
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Robolectric is needed even though this is pure arithmetic: `ColorUtils.calculateContrast`
 *  reads channels through `android.graphics.Color`, whose statics are stubs under plain JUnit. */
@RunWith(RobolectricTestRunner::class)
class ThemeContrastTest {
    @Test fun blackOnWhiteIsTheMaximum() {
        assertEquals(21.0, ThemeContrast.ratio(Color.BLACK, Color.WHITE), 0.1)
    }

    @Test fun identicalColoursFail() {
        assertFalse(ThemeContrast.passes(Color.GRAY, Color.GRAY))
    }

    @Test fun thresholdIsFourPointFive() {
        assertEquals(4.5, ThemeContrast.MIN_RATIO, 0.0)
    }

    /** Soft Lavender's key label on its key, from the spec: 16.46:1. */
    @Test fun theSpecsSoftLavenderLabelOnKeyPasses() {
        assertTrue(ThemeContrast.passes(0xFF1F1B3A.toInt(), Color.WHITE))
        assertEquals(16.46, ThemeContrast.ratio(0xFF1F1B3A.toInt(), Color.WHITE), 0.01)
    }

    /** A pair from the same palette that genuinely fails: Soft Lavender's hint colour on its
     *  accent, 4.26:1. This is the kind of combination the editor has to warn about. */
    @Test fun hintOnAccentFails() {
        assertFalse(ThemeContrast.passes(0xFF5D5875.toInt(), 0xFFCFC7FF.toInt()))
        assertEquals(4.26, ThemeContrast.ratio(0xFF5D5875.toInt(), 0xFFCFC7FF.toInt()), 0.01)
    }

    /** The plan offered hint-on-functional-key as its failing example, but it is 4.80:1 and
     *  passes. Asserted here so the correction is recorded rather than silently swapped out. */
    @Test fun hintOnFunctionalKeyPassesContraryToThePlan() {
        assertEquals(4.80, ThemeContrast.ratio(0xFF5D5875.toInt(), 0xFFDCD7EC.toInt()), 0.01)
        assertTrue(ThemeContrast.passes(0xFF5D5875.toInt(), 0xFFDCD7EC.toInt()))
    }

    /** Contrast is a property of the pair, not of which one is the text. */
    @Test fun ratioIsSymmetric() {
        val a = 0xFF1F1B3A.toInt()
        val b = 0xFFDCD7EC.toInt()
        assertEquals(ThemeContrast.ratio(a, b), ThemeContrast.ratio(b, a), 0.0001)
    }

    /** Just above and just below the line, to pin the boundary direction. */
    @Test fun theThresholdIsInclusive() {
        assertTrue(ThemeContrast.passes(0xFF595959.toInt(), Color.WHITE)) // 7.0:1
        assertFalse(ThemeContrast.passes(0xFF949494.toInt(), Color.WHITE)) // 3.03:1
    }
}
