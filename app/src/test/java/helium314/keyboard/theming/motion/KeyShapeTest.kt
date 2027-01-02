// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.theming.motion

import org.junit.Test
import kotlin.test.assertEquals

class KeyShapeTest {
    private fun radius(scale: Float, rest: Float = 12f, pressed: Float = 2f, side: Float = 50f) =
        KeyShape.radiusPx(scale, rest, pressed, side)

    @Test fun aRestingKeyHasItsRestingRadius() = assertEquals(12f, radius(1f), 0.001f)

    @Test fun aFullyPressedKeyHasThePressedRadius() =
        assertEquals(2f, radius(MotionSpec.KEY_PRESS_SCALE), 0.001f)

    @Test fun halfwayDownIsHalfwayBetween() =
        assertEquals(7f, radius((1f + MotionSpec.KEY_PRESS_SCALE) / 2f), 0.001f)

    /** The size may overshoot on the way back, the shape must not. */
    @Test fun theReleaseOvershootKeepsTheRestingRadius() = assertEquals(12f, radius(1.03f), 0.001f)

    @Test fun goingBelowThePressedScaleStopsAtThePressedRadius() = assertEquals(2f, radius(0.5f), 0.001f)

    /** Drawing stops at half the shorter side anyway. Clamping first spreads the change over the
     *  whole press instead of finishing it early. */
    @Test fun aTargetLargerThanTheKeyUsesTheWholePress() {
        assertEquals(25f, radius(MotionSpec.KEY_PRESS_SCALE, pressed = 60f), 0.001f)
        assertEquals(18.5f, radius((1f + MotionSpec.KEY_PRESS_SCALE) / 2f, pressed = 60f), 0.001f)
    }

    @Test fun aRestingRadiusLargerThanTheKeyIsClampedToo() = assertEquals(25f, radius(1f, rest = 500f), 0.001f)
}
