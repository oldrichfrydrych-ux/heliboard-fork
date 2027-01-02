// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.theming.motion

import android.view.inputmethod.EditorInfo
import helium314.keyboard.latin.utils.InputTypeUtils
import kotlin.math.PI
import kotlin.math.hypot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class EnterShapeTest {
    @Test fun `the shape says what Enter does`() {
        assertEquals(EnterShape.NEW_LINE, EnterShape.of(EditorInfo.IME_ACTION_NONE))
        assertEquals(EnterShape.SCALLOPED, EnterShape.of(EditorInfo.IME_ACTION_SEND))
        assertEquals(EnterShape.CIRCLE, EnterShape.of(EditorInfo.IME_ACTION_SEARCH))
        assertEquals(EnterShape.CIRCLE, EnterShape.of(EditorInfo.IME_ACTION_GO))
        for (action in listOf(
            EditorInfo.IME_ACTION_NEXT, EditorInfo.IME_ACTION_PREVIOUS, EditorInfo.IME_ACTION_DONE,
            EditorInfo.IME_ACTION_UNSPECIFIED, InputTypeUtils.IME_ACTION_CUSTOM_LABEL,
        )) assertEquals(EnterShape.PILL, EnterShape.of(action), "$action")
    }

    @Test fun `the keyboard's own action is an action whatever the field wants`() {
        assertEquals(EnterShape.PILL, EnterShape.of(EditorInfo.IME_ACTION_NONE, internal = true))
    }

    /** Some icon sets have no icon for an action and show a word, which a circle would cut off. */
    @Test fun `a word gets the whole width`() {
        assertEquals(EnterShape.PILL, EnterShape.of(EditorInfo.IME_ACTION_SEARCH, hasWord = true))
        assertEquals(EnterShape.PILL, EnterShape.of(EditorInfo.IME_ACTION_SEND, hasWord = true))
        assertEquals(EnterShape.NEW_LINE, EnterShape.of(EditorInfo.IME_ACTION_NONE, hasWord = true))
    }

    private val right = 0.0
    private val down = PI / 2
    private fun EnterShape.at(angle: Double, corner: Float = 10f) = reach(angle, 120f, 80f, corner)

    @Test fun `a rectangle reaches its sides and not quite its corner`() {
        for (shape in listOf(EnterShape.NEW_LINE, EnterShape.PILL)) {
            assertEquals(60f, shape.at(right), 0.01f)
            assertEquals(40f, shape.at(down), 0.01f)
        }
        val corner = kotlin.math.atan2(40.0, 60.0)
        val whole = hypot(60f, 40f)
        assertEquals(whole, EnterShape.NEW_LINE.at(corner, corner = 0f), 0.01f)
        assertTrue(EnterShape.NEW_LINE.at(corner) < whole)
        assertTrue(EnterShape.PILL.at(corner) < EnterShape.NEW_LINE.at(corner))
        assertEquals(EnterShape.PILL.at(corner), EnterShape.NEW_LINE.at(corner, corner = 500f), 0.01f)
    }

    @Test fun `a circle is a circle and the teeth stay inside it`() {
        val reaches = (0 until 360).map { it * PI / 180 }
        assertTrue(reaches.all { EnterShape.CIRCLE.at(it) == 40f })
        val teeth = reaches.map { EnterShape.SCALLOPED.at(it) }
        assertEquals(40f, teeth.max(), 0.05f)
        assertEquals(34f, teeth.min(), 0.05f)
        assertEquals(40f, EnterShape.SCALLOPED.at(-PI / 2), 0.01f, "a tooth is on top")
        assertEquals(EnterShape.LOBES, teeth.indices.count { i ->
            teeth[i] >= teeth[(i + 359) % 360] && teeth[i] > teeth[(i + 1) % 360]
        })
    }

    /** Anything that reached outside the key would be cut off. */
    @Test fun `no shape leaves its key`() {
        for (shape in EnterShape.entries) for (degree in 0 until 360) {
            val angle = degree * PI / 180
            val reach = shape.at(angle)
            assertTrue(kotlin.math.abs(reach * kotlin.math.cos(angle)) <= 60.01, "$shape $degree")
            assertTrue(kotlin.math.abs(reach * kotlin.math.sin(angle)) <= 40.01, "$shape $degree")
        }
    }
}
