// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.swipe.harness

import helium314.keyboard.swipe.IndexedWord
import helium314.keyboard.swipe.SwipeDecoder
import helium314.keyboard.swipe.WordIndex
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

/**
 * The harness, on a fixture of two recorded gestures.
 *
 * One is labelled and traces `hey` across three keys; the other has no target word, which is what
 * a background-mode recording looks like. The second must be skipped rather than counted as a
 * miss, or every number the harness reports is wrong in the same direction.
 */
class SwipeHarnessTest {
    private val records = SwipeHarness.parse(File("src/test/resources/swipe/fixture.json").readText())

    private fun indexOf(vararg words: String) =
        WordIndex(words.map { IndexedWord(it, 0.9f) })

    @Test fun theRecordedFormatParses() {
        assertEquals(2, records.size)
        assertEquals("hey", records.first().targetWord)
        assertEquals(3, records.first().keyboardInfo.keys.size)
    }

    @Test fun aRecordsKeyboardBecomesAKeyMap() {
        assertNotNull(records.first().keyMap().centreOf('h'))
        // the recorded key's popups come with it, so an accent resolves to its base key
        assertEquals(records.first().keyMap().centreOf('e'), records.first().keyMap().centreOf('ě'))
    }

    @Test fun aRecordWithNoTargetWordIsNotScored() {
        val index = indexOf("hey")
        assertEquals(1, SwipeHarness.run(records, SwipeDecoder(index), index).samples)
    }

    @Test fun theReportCountsTopOneAndTopThree() {
        val index = indexOf("hey")
        val report = SwipeHarness.run(records, SwipeDecoder(index), index)
        assertEquals(1f, report.top1)
        assertEquals(1f, report.top3)
        assertEquals(1, report.indexWords)
    }

    @Test fun aWrongDecodeCountsAgainstTopOne() {
        val index = indexOf("zzz")
        val report = SwipeHarness.run(records, SwipeDecoder(index), index)
        assertEquals(0f, report.top1)
        assertEquals(0f, report.top3)
    }

    @Test fun anEmptySetReportsNothingRatherThanDividingByZero() {
        val index = indexOf("hey")
        assertEquals(0, SwipeHarness.run(emptyList(), SwipeDecoder(index), index).samples)
    }
}
