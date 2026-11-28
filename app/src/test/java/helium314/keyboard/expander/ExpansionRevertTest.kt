// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.expander

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * Backspace right after an expansion turns it back into the abbreviation.
 *
 * The decision is pure — a record plus the text either side of the cursor — which is the only way
 * the `{cursor}` case is testable at all: there the cursor lands *inside* the inserted text, so
 * looking only at what precedes it could never match.
 */
class ExpansionRevertTest {
    @Test fun aFreshExpansionReverts() {
        val record = LastExpansion(trigger = ";dk", inserted = "Děkuji", cursorWithin = 6)
        assertEquals(
            Revert(replaced = "Děkuji", insert = ";dk"),
            ExpanderEngine.revertFor(record, "Děkuji", ""),
        )
    }

    /** Review Focus 3: with `{cursor}` the cursor is left inside the expansion, so both sides of
     *  it have to be checked and both have to be deleted. */
    @Test fun anExpansionWithTheCursorInsideItReverts() {
        val record = LastExpansion(trigger = ";zj", inserted = "Dear , regards", cursorWithin = 5)
        assertEquals(
            Revert(replaced = "Dear , regards", insert = ";zj"),
            ExpanderEngine.revertFor(record, "Dear ", ", regards"),
        )
    }

    /**
     * A delimiter expansion inserted its separator too, so the record covers it and the
     * abbreviation comes back with it: reverting `;dk ` leaves `;dk `, not `;dk`.
     */
    @Test fun aDelimiterExpansionRevertsAndKeepsItsSeparator() {
        val record = LastExpansion(trigger = ";dk ", inserted = "Děkuji ", cursorWithin = 7)
        assertEquals(
            Revert(replaced = "Děkuji ", insert = ";dk "),
            ExpanderEngine.revertFor(record, "Děkuji ", ""),
        )
    }

    @Test fun noRecordMeansNoRevert() {
        assertNull(ExpanderEngine.revertFor(null, "Děkuji", ""))
    }

    @Test fun textThatNoLongerMatchesTheRecordMeansNoRevert() {
        val record = LastExpansion(trigger = ";dk", inserted = "Děkuji", cursorWithin = 6)
        // the user typed on after the expansion, so the cursor is no longer against it
        assertNull(ExpanderEngine.revertFor(record, "Děkuji x", ""))
    }

    @Test fun textAfterTheCursorThatNoLongerMatchesMeansNoRevert() {
        val record = LastExpansion(trigger = ";zj", inserted = "Dear , regards", cursorWithin = 5)
        assertNull(ExpanderEngine.revertFor(record, "Dear ", " something else"))
    }
}
