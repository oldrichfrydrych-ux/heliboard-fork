// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.swipe

import org.junit.Test
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * That a build request cannot fall between a walk deciding to stop and it having stopped.
 *
 * The old pair of `AtomicBoolean`s left a window there: the loop took its last look at `walkAgain`
 * and exited, and until the `finally` cleared `walking` an asker still saw a walk running. It
 * folded its request into a walk that was already over, and nobody built it. The symptom is a
 * vocabulary that stays stale until something else asks, which is why it was never noticed.
 *
 * No Android here, deliberately, like the rest of this service's tests.
 */
class WalkGateTest {

    @Test fun aRequestArrivingAfterTheWalkStoppedIsNotFoldedIntoIt() {
        val gate = WalkGate()
        gate.beginWalk()

        assertTrue(gate.finishWalk(), "nothing was asked for, so the walk should be over")

        assertFalse(
            gate.foldIntoRunningWalk(),
            "folded a request into a walk that had already stopped, which is how it got lost",
        )
    }

    @Test fun aRequestArrivingDuringTheWalkMakesItGoRoundAgain() {
        val gate = WalkGate()
        gate.beginWalk()

        assertTrue(gate.foldIntoRunningWalk(), "a walk is running; the request should fold into it")

        assertFalse(gate.finishWalk(), "a request was folded in, so the walk should go round again")
        assertTrue(gate.finishWalk(), "nothing more was asked for, so now it is over")
    }

    @Test fun aFailedWalkLeavesTheWorkToTheNextAsker() {
        val gate = WalkGate()
        gate.beginWalk()
        gate.foldIntoRunningWalk()

        gate.abandonWalk()

        assertFalse(gate.foldIntoRunningWalk(), "the failed walk still looks like it is running")
    }

    /**
     * The invariant, hammered at the exact interleaving that used to lose a request.
     *
     * Either the asker folded in and the walk goes round again, or the asker did not fold and owns
     * the work itself. Those are the same boolean. Anything else means a request vanished, or two
     * walks ran for one request.
     */
    @Test fun noRequestIsLostWhicheverWayTheTwoRace() {
        repeat(5000) { attempt ->
            val gate = WalkGate()
            gate.beginWalk()
            val folded = AtomicBoolean(false)
            val wentRoundAgain = AtomicBoolean(false)

            val asker = Thread { folded.set(gate.foldIntoRunningWalk()) }
            val walker = Thread { wentRoundAgain.set(!gate.finishWalk()) }
            asker.start()
            walker.start()
            asker.join()
            walker.join()

            assertEquals(
                folded.get(),
                wentRoundAgain.get(),
                "attempt $attempt: folded=${folded.get()} but wentRoundAgain=${wentRoundAgain.get()}",
            )
        }
    }
}
