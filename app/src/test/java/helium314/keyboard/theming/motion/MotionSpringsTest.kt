// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.theming.motion

import android.content.Context
import android.view.View
import androidx.test.core.app.ApplicationProvider
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.Test
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
class MotionSpringsTest {
    private val context get() = ApplicationProvider.getApplicationContext<Context>()

    @Test fun springForceCarriesTheSpec() {
        val force = MotionSprings.springForce(SpringSpec(0.6f, 800f))
        assertEquals(0.6f, force.dampingRatio)
        assertEquals(800f, force.stiffness)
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
}
