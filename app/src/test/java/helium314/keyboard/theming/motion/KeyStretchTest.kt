// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.theming.motion

import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import helium314.keyboard.keyboard.Key
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
class KeyStretchTest {
    private class Started(val from: Float, val to: Float, val spec: SpringSpec, val onValue: (Float) -> Unit, val onEnd: () -> Unit)
    private val started = mutableListOf<Started>()
    private val stretch = KeyStretch({ from, to, spec, _, _, onValue, onEnd ->
        started += Started(from, to, spec, onValue, onEnd)
        Cancellable { }
    }) {}
    private val space = Key(" ", null, 32, null, null, 0, Key.BACKGROUND_TYPE_SPACEBAR, 0, 0, 500, 100, 0, 0)

    private fun edges(): Pair<Int, Int> {
        val background = GradientDrawable().apply { bounds = Rect(0, 0, 500, 100) }
        stretch.apply(space, background)
        return background.bounds.left to background.bounds.right
    }

    @Test fun `it grows with the distance and never past the room a held key leaves`() {
        assertEquals(0f, KeyStretch.stretch(0f, 500f))
        val amounts = (1..40).map { KeyStretch.stretch(it * 20f, 500f) }
        assertEquals(amounts.sorted(), amounts)
        assertEquals(30f, amounts.last(), 0.1f)
        assertTrue(amounts.all { it <= 30f })
        assertEquals(0f, KeyStretch.stretch(50f, 0f))
    }

    @Test fun `only the edge on the finger's side moves`() {
        stretch.move(space, 40)
        assertEquals(0 to 500, edges(), "it jumped when the swipe began")
        stretch.move(space, 140)
        val (left, right) = edges()
        assertEquals(0, left)
        assertTrue(right in 510..530, "$right")
        stretch.move(space, -400)
        assertEquals(500, edges().second)
        assertTrue(edges().first in -30..-20, "${edges().first}")
    }

    @Test fun `it springs back after the release`() {
        stretch.move(space, 10)
        stretch.move(space, 200)
        val held = stretch.offsetOf(space)
        stretch.release(space)
        assertEquals(held, started.single().from)
        assertEquals(SpringSpec(0.6f, 800f), started.single().spec)
        started.single().onValue(-2f)
        assertEquals(0 to 498, edges(), "the overshoot belongs to the same edge")
        started.single().onEnd()
        assertEquals(0 to 500, edges())
    }

    @Test fun `without motion nothing stretches`() {
        stretch.motion = Motion(MotionProfile.NONE, 1f, false)
        stretch.move(space, 10)
        stretch.move(space, 200)
        stretch.release(space)
        assertEquals(0 to 500, edges())
        assertTrue(started.isEmpty())
    }

    @Test fun `releasing a key that was not stretched does nothing`() {
        stretch.release(space)
        assertTrue(started.isEmpty())
    }
}
