// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.swipe.harness

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class PairedComparisonTest {
    @Test fun onlyTheGesturesTheyDisagreeOnCount() {
        val result = PairedComparison.of(
            booleanArrayOf(true, true, false, false, false),
            booleanArrayOf(true, false, true, true, false),
        )
        assertEquals(PairedComparison(fixed = 2, broken = 1), result)
    }

    /** Against the binomial by hand: 2 * (1 + 10) / 1024, and 2 * 1 / 32. */
    @Test fun pIsTheExactTwoSidedBinomial() {
        assertEquals(22.0 / 1024, PairedComparison(9, 1).p, 1e-12)
        assertEquals(2.0 / 32, PairedComparison(0, 5).p, 1e-12)
    }

    @Test fun anEvenSplitAndNoDisagreementAreNoEvidence() {
        assertEquals(1.0, PairedComparison(4, 4).p)
        assertEquals(1.0, PairedComparison(0, 0).p)
    }

    @Test fun differentGesturesCannotBePaired() {
        assertFailsWith<IllegalArgumentException> { PairedComparison.of(BooleanArray(2), BooleanArray(3)) }
    }
}
