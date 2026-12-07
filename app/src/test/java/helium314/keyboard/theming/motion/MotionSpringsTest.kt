// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.theming.motion

import android.content.Context
import android.view.View
import androidx.test.core.app.ApplicationProvider
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
class MotionSpringsTest {
    private val context get() = ApplicationProvider.getApplicationContext<Context>()

    @Test fun springForceCarriesTheSpec() {
        val force = MotionSprings.springForce(SpringSpec(0.6f, 800f))
        assertEquals(0.6f, force.dampingRatio)
        assertEquals(800f, force.stiffness)
    }

    /**
     * A spring built on a `FloatValueHolder` takes `MIN_VISIBLE_CHANGE_PIXELS` (1f) as its
     * visible-change unit, which makes its value threshold 0.75. The press travels 0.12, so such a
     * spring is "at equilibrium" on its very first frame and the key never moves. The threshold has
     * to be smaller than the distance the thing being animated actually travels.
     */
    @Test fun aScaleSpringsThresholdIsSmallerThanTheDistanceThePressTravels() {
        val travel = 1f - MotionSpec.KEY_PRESS_SCALE
        val animation = MotionSprings.scaleSpring(MotionSpec.KEY_PRESS_SCALE, 1f, SpringSpec(1f, 3800f))
        val valueThreshold = animation.minimumVisibleChange * 0.75f
        assertTrue(
            valueThreshold < travel,
            "value threshold $valueThreshold must be under the $travel a press travels",
        )
    }

    @Test fun chipStaggerIsCappedSoAChipCannotStayInvisibleForAWholeWord() {
        val slow = Motion(MotionProfile.EXPRESSIVE, 3f, true)
        assertEquals(0L, slow.chipStaggerMs(0))
        assertEquals(MotionSpec.CHIP_STAGGER_CAP_MS, slow.chipStaggerMs(1))
        assertEquals(MotionSpec.CHIP_STAGGER_CAP_MS, slow.chipStaggerMs(2))
        // at the default speed the cap does not bite
        val normal = Motion(MotionProfile.EXPRESSIVE, 1f, true)
        assertEquals(45L, normal.chipStaggerMs(1))
    }

    @Test fun staggerDelaysAreOneStepPerSiblingAndThenFlat() {
        val m = Motion(MotionProfile.EXPRESSIVE, 1f, true)
        assertEquals(listOf(0L, 45L, 90L, 135L, 135L), MotionSprings.staggerDelays(5, m))
        assertEquals(emptyList<Long>(), MotionSprings.staggerDelays(0, m))
    }

    // the key preview choreographer hands views back to a free list; a view that
    // comes back mid-animation must not arrive half-scaled at the next key
    @Test fun cancelAndResetRestoresEveryAnimatedProperty() {
        val view = View(context).apply {
            scaleX = 0.5f; scaleY = 0.5f; alpha = 0.2f; translationX = 9f; translationY = 7f
        }
        MotionSprings.cancelAndReset(view)
        assertEquals(1f, view.scaleX)
        assertEquals(1f, view.scaleY)
        assertEquals(1f, view.alpha)
        assertEquals(0f, view.translationX)
        assertEquals(0f, view.translationY)
    }

    // The popup panels place their container with View.setX/setY, and those write *translation*.
    // Resetting translation on such a view does not put it back to rest, it throws it to the
    // top-left corner of its parent -- which for the accent panel is the top of the screen.
    @Test fun cancelAndResetKeepingPositionLeavesWhereSetXAndSetYPutTheView() {
        val view = View(context).apply {
            scaleX = 0.7f; scaleY = 0.7f; alpha = 0f
            x = 120f; y = 340f
        }
        MotionSprings.cancelAndResetKeepingPosition(view)
        assertEquals(1f, view.scaleX)
        assertEquals(1f, view.scaleY)
        assertEquals(1f, view.alpha)
        assertEquals(120f, view.x)
        assertEquals(340f, view.y)
    }
}
