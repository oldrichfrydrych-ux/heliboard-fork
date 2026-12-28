// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.theming.motion

import helium314.keyboard.keyboard.Key
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Records what was started instead of animating, so the bookkeeping can be tested without a
 *  frame clock. The spring maths is `androidx.dynamicanimation`'s contract, not ours. */
private class FakeSpringDriver : SpringDriver {
    class Started(
        val from: Float,
        val to: Float,
        val spec: SpringSpec,
        val delayMs: Long,
        val minVisibleChange: Float,
        val onValue: (Float) -> Unit,
        val onEnd: () -> Unit,
    ) {
        var cancelled = false
    }

    val started = mutableListOf<Started>()

    override fun start(
        from: Float,
        to: Float,
        spec: SpringSpec,
        delayMs: Long,
        minVisibleChange: Float,
        onValue: (Float) -> Unit,
        onEnd: () -> Unit,
    ): Cancellable {
        val s = Started(from, to, spec, delayMs, minVisibleChange, onValue, onEnd)
        started.add(s)
        return Cancellable { s.cancelled = true }
    }
}

@RunWith(RobolectricTestRunner::class)
class KeyMotionTest {
    private val expressive = Motion(MotionProfile.EXPRESSIVE, 1f, true)

    // Key has value equality on position, code and label, so distinct labels give distinct keys.
    private fun key(label: String, y: Int = 0) =
        Key(label, null, label[0].code, null, null, 0, Key.BACKGROUND_TYPE_NORMAL, 0, y, 40, 40, 0, 0)

    private val keyA = key("a")
    private val keyB = key("b")
    private val keyC = key("c")
    private val keyD = key("d")
    private val keyE = key("e")

    private fun motion(driver: SpringDriver) = KeyMotion(driver) {}.apply { motion = expressive }

    @Test fun pressShrinksTowardsTheConstantAndReleaseReturnsToOne() {
        val driver = FakeSpringDriver()
        val m = motion(driver)
        m.press(keyA)
        assertEquals(MotionSpec.KEY_PRESS_SCALE, driver.started.last().to)
        assertEquals(SpringSpec(1.0f, 3800f), driver.started.last().spec) // PRESS_DOWN
        driver.started.last().onValue(0.9f)
        assertEquals(0.9f, m.scaleOf(keyA))
        m.release(keyA)
        assertEquals(1f, driver.started.last().to)
        assertEquals(SpringSpec(0.6f, 800f), driver.started.last().spec) // SPATIAL_FAST
    }

    @Test fun anUntouchedKeyIsNotScaledOrOffset() {
        val m = motion(FakeSpringDriver())
        assertEquals(1f, m.scaleOf(keyA))
        assertEquals(0f, m.offsetYOf(keyA))
    }

    @Test fun aSettledSpringLeavesNoEntry() {
        val driver = FakeSpringDriver()
        val m = motion(driver)
        m.press(keyA)
        m.release(keyA)
        driver.started.last().onEnd()
        assertEquals(0, m.runningCount)
        assertEquals(1f, m.scaleOf(keyA))
    }

    /** A held key stays down. The press spring settles in about a tenth of a second, and settling
     *  used to drop the entry whatever the finger was doing: the key jumped back to full size under
     *  it, and the release that followed found nothing to animate. */
    @Test fun aHeldKeyStaysShrunkAfterItsSpringSettles() {
        val driver = FakeSpringDriver()
        val m = motion(driver)
        m.press(keyA)
        driver.started.last().onValue(0.89f)
        driver.started.last().onEnd()
        assertEquals(MotionSpec.KEY_PRESS_SCALE, m.scaleOf(keyA))

        m.release(keyA)
        assertEquals(2, driver.started.size, "the release did not animate")
        assertEquals(MotionSpec.KEY_PRESS_SCALE, driver.started.last().from)
        assertEquals(1f, driver.started.last().to)
        driver.started.last().onEnd()
        assertEquals(0, m.runningCount)
        assertEquals(1f, m.scaleOf(keyA))
    }

    /** Only a press is held where its spring left it; a key that rose is finished. */
    @Test fun aKeyThatHasRisenLeavesNoEntry() {
        val driver = FakeSpringDriver()
        val m = motion(driver)
        m.rise(listOf(listOf(keyA)))
        driver.started.last().onEnd()
        assertEquals(0, m.runningCount)
    }

    // Review Focus 4: the squish is skipped during gesture typing, so a release can arrive with
    // nothing to release
    @Test fun releasingAKeyThatWasNeverPressedDoesNothing() {
        val driver = FakeSpringDriver()
        val m = motion(driver)
        m.release(keyA)
        assertEquals(0, driver.started.size)
        assertEquals(1f, m.scaleOf(keyA))
    }

    // Review Focus 5
    @Test fun aFifthConcurrentPressEvictsTheOldestAndLeavesNoEntry() {
        val driver = FakeSpringDriver()
        val m = motion(driver)
        listOf(keyA, keyB, keyC, keyD).forEach { m.press(it) }
        assertEquals(4, m.runningCount)
        m.press(keyE)
        assertEquals(4, m.runningCount)
        assertTrue(driver.started.first().cancelled)
        assertEquals(1f, m.scaleOf(keyA)) // evicted to its end state, not left shrunk
    }

    // Review Focus 3
    @Test fun clearCancelsEverythingAndRestoresEveryKey() {
        val driver = FakeSpringDriver()
        val m = motion(driver)
        m.press(keyA)
        driver.started.last().onValue(0.9f)
        m.clear()
        assertEquals(0, m.runningCount)
        assertEquals(1f, m.scaleOf(keyA))
        assertTrue(driver.started.all { it.cancelled })
    }

    @Test fun turningMotionOffClearsWhatIsRunning() {
        val driver = FakeSpringDriver()
        val m = motion(driver)
        m.press(keyA)
        m.motion = Motion(MotionProfile.NONE, 1f, false)
        assertEquals(0, m.runningCount)
        assertEquals(1f, m.scaleOf(keyA))
    }

    @Test fun pressIsIgnoredWhileMotionIsOff() {
        val driver = FakeSpringDriver()
        val m = KeyMotion(driver) {}.apply { motion = Motion(MotionProfile.NONE, 1f, false) }
        m.press(keyA)
        assertEquals(0, driver.started.size)
    }

    /** Tapping a key that is still rising must put it back in its place before squishing it.
     *  Otherwise it draws at its frozen mid-rise offset for the whole press, and the repaint that
     *  follows is too narrow to clean up the band it painted below itself. */
    @Test fun pressingARisingKeyClearsItsOffset() {
        val driver = FakeSpringDriver()
        val m = motion(driver)
        m.rise(listOf(listOf(keyA)))
        driver.started.last().onValue(6f)
        assertEquals(6f, m.offsetYOf(keyA))
        m.press(keyA)
        assertEquals(0f, m.offsetYOf(keyA))
    }

    /** Review Focus 4, the case the first round missed: release is deliberately not guarded by
     *  sInGesture, so it can arrive for a key that is only rising. It must leave the rise alone
     *  rather than cancelling it and starting a 1f-to-1f spring from nowhere. */
    @Test fun releasingAKeyThatIsOnlyRisingLeavesTheRiseAlone() {
        val driver = FakeSpringDriver()
        val m = motion(driver)
        m.rise(listOf(listOf(keyA)))
        val riseSpring = driver.started.single()
        m.release(keyA)
        assertEquals(1, driver.started.size)
        assertFalse(riseSpring.cancelled)
    }

    @Test fun rowsOfGroupsKeysByTheirTopEdgeAscending() {
        val rows = KeyMotion.rowsOf(listOf(key("x", 100), key("y", 0), key("z", 100), key("w", 50)))
        assertEquals(listOf(0, 50, 100), rows.map { it.first().y })
        assertEquals(listOf(1, 1, 2), rows.map { it.size })
    }

    @Test fun riseStartsOneSpringPerGroupAndStaggersThem() {
        val driver = FakeSpringDriver()
        val m = motion(driver)
        m.rise(listOf(listOf(keyA), listOf(keyB, keyC)))
        assertEquals(3, driver.started.size) // one per key, delayed per group
        assertEquals(SpringSpec(0.8f, 380f), driver.started.last().spec) // SPATIAL_DEFAULT
        assertEquals(listOf(12f, 12f, 12f), driver.started.map { it.from })
        assertEquals(listOf(0f, 0f, 0f), driver.started.map { it.to })
        // one step per group, and the two keys sharing a group share its step
        assertEquals(listOf(0L, 45L, 45L), driver.started.map { it.delayMs })
    }

    /** A rise is a one-shot entrance for a whole keyboard, so it must not be throttled by the cap
     *  that bounds concurrent presses. */
    @Test fun aRiseIsNotLimitedByThePressCap() {
        val driver = FakeSpringDriver()
        val m = motion(driver)
        m.rise(listOf(listOf(keyA), listOf(keyB), listOf(keyC), listOf(keyD), listOf(keyE)))
        assertEquals(5, driver.started.size)
        assertEquals(5, m.runningCount)
    }
}
