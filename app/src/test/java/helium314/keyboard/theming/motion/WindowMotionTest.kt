// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.theming.motion

import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

@RunWith(RobolectricTestRunner::class)
class WindowMotionTest {
    @Test fun anEnabledThemeGetsTheKeyboardWindowAnimation() {
        val style = WindowMotion.styleFor(Motion(MotionProfile.EXPRESSIVE, 1f, true))
        assertNotEquals(0, style)
    }

    /** Zero is the platform's "no window animation", so turning motion off really removes it
     *  rather than playing it at a shorter duration. */
    @Test fun motionOffMeansNoWindowAnimationAtAll() {
        assertEquals(0, WindowMotion.styleFor(Motion(MotionProfile.NONE, 1f, false)))
    }

    /** The profile does not change the window animation: a window animation style is static XML,
     *  so Standard and Expressive share one. Only on and off differ. */
    @Test fun bothSchemesShareTheSameWindowAnimation() {
        val expressive = WindowMotion.styleFor(Motion(MotionProfile.EXPRESSIVE, 1f, true))
        val standard = WindowMotion.styleFor(Motion(MotionProfile.STANDARD, 1f, true))
        assertEquals(expressive, standard)
    }
}
