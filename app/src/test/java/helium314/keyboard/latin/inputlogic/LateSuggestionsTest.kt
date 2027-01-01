// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.inputlogic

import android.os.Handler
import android.os.Looper
import helium314.keyboard.latin.suggestions.SuggestedWords
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.util.concurrent.CountDownLatch
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Which updates of the suggestion strip are worked out and shown, and which are too late. */
@RunWith(RobolectricTestRunner::class)
class LateSuggestionsTest {
    private val late = LateSuggestions(Handler(Looper.getMainLooper()))
    private val words = SuggestedWords.emptyInstance
    private var shown = 0

    @Test fun wordsAreShownOnceOnTheMainThread() {
        val answer = late.await({ true }) { shown++ }
        assertTrue(late.isUnderWay)
        answer.onReady(words)
        assertEquals(0, shown, "shown on the thread of the worker")
        idle()
        assertEquals(1, shown)
        assertFalse(late.isUnderWay)
    }

    /** A space drops the update and asks again, and has to wait for whatever is still queued. */
    @Test fun aDroppedUpdateIsNeitherWorkedOutNorShown() {
        val answer = late.await({ true }) { shown++ }
        late.drop()
        assertFalse(answer.isAwaited)
        answer.onReady(words)
        idle()
        assertEquals(0, shown)
    }

    @Test fun aNewUpdateTakesThePlaceOfTheOneBefore() {
        val old = late.await({ true }) { shown += 100 }
        val new = late.await({ true }) { shown++ }
        assertFalse(old.isAwaited)
        old.onReady(words)
        new.onReady(words)
        idle()
        assertEquals(1, shown)
    }

    @Test fun wordsNobodyWantsAnyMoreAreNotShown() {
        late.await({ false }) { shown++ }.onReady(words)
        idle()
        assertEquals(0, shown)
        assertFalse(late.isUnderWay)
    }

    /** Starting over would cost the time the update has already had, and could then run out of it. */
    @Test fun aSpaceWaitsForTheUpdateUnderWay() {
        val answer = late.await({ true }) { shown++ }
        val worker = thread { answer.work { Thread.sleep(50); answer.onReady(words) } }

        assertTrue(late.finish(5000))

        assertEquals(1, shown)
        assertFalse(late.isUnderWay)
        worker.join()
        idle()
        assertEquals(1, shown, "shown a second time")
    }

    /** The worker does one thing at a time, so what comes next must not be timed from before that. */
    @Test fun anUpdateForAnotherWordIsWaitedOutButNotShown() {
        val answer = late.await({ false }) { shown++ }
        val begun = CountDownLatch(1)
        var ended = false
        val worker = thread { answer.work { begun.countDown(); Thread.sleep(50); ended = true; answer.onReady(words) } }
        begun.await()

        assertFalse(late.finish(5000), "its words would do for the new word")

        assertTrue(ended)
        worker.join()
        idle()
        assertEquals(0, shown)
        assertFalse(late.isUnderWay)
    }

    @Test fun anUpdateThatTakesTooLongIsGivenUp() {
        val answer = late.await({ true }) { shown++ }

        assertTrue(late.finish(20), "it would be waited for all over again")

        assertFalse(late.isUnderWay)
        answer.onReady(words)
        idle()
        assertEquals(0, shown)
    }

    @Test fun withNothingUnderWayThereIsNothingToWaitFor() = assertFalse(late.finish(5000))

    @Test fun workNobodyWaitsForIsNotBegun() {
        val answer = late.await({ true }) { shown++ }
        late.drop()
        answer.work { shown++ }
        assertEquals(0, shown)
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()
}
