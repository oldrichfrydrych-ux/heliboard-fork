// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.expander

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * Backspace right after an expansion turns it back into the abbreviation.
 *
 * The decision is pure — a record, where the cursor was left, and the text either side of it —
 * which is the only way the `{cursor}` case is testable at all: there the cursor lands *inside*
 * the inserted text, so looking only at what precedes it could never match.
 *
 * The text after the cursor arrives as a supplier rather than a value, because reading it is the
 * one expensive thing on this path: `RichInputConnection` does not cache it, so every read is an
 * IPC to the app. Backspace is a key that repeats, so the engine decides whether that read is
 * needed at all before anyone pays for it.
 */
class ExpansionRevertTest {
    /** Counts how often the after-cursor text was actually asked for. */
    private class After(private val text: String) : () -> CharSequence {
        var calls = 0
        override fun invoke(): CharSequence { calls++; return text }
    }

    @Test fun aFreshExpansionReverts() {
        val record = LastExpansion(trigger = ";dk", inserted = "Děkuji", cursorWithin = 6, cursorEnd = 6)
        assertEquals(
            Revert(replaced = "Děkuji", insert = ";dk", afterCursor = 0),
            ExpanderEngine.revertFor(record, 6, "Děkuji", After("")),
        )
    }

    /** Review Focus 3: with `{cursor}` the cursor is left inside the expansion, so both sides of
     *  it have to be checked and both have to be deleted. */
    @Test fun anExpansionWithTheCursorInsideItReverts() {
        val record = LastExpansion(trigger = ";zj", inserted = "Dear , regards", cursorWithin = 5, cursorEnd = 5)
        assertEquals(
            Revert(replaced = "Dear , regards", insert = ";zj", afterCursor = 9),
            ExpanderEngine.revertFor(record, 5, "Dear ", After(", regards")),
        )
    }

    /**
     * A delimiter expansion inserted its separator too, so the record covers it and the
     * abbreviation comes back with it: reverting `;dk ` leaves `;dk `, not `;dk`.
     */
    @Test fun aDelimiterExpansionRevertsAndKeepsItsSeparator() {
        val record = LastExpansion(trigger = ";dk ", inserted = "Děkuji ", cursorWithin = 7, cursorEnd = 7)
        assertEquals(
            Revert(replaced = "Děkuji ", insert = ";dk ", afterCursor = 0),
            ExpanderEngine.revertFor(record, 7, "Děkuji ", After("")),
        )
    }

    @Test fun noRecordMeansNoRevert() {
        assertNull(ExpanderEngine.revertFor(null, 6, "Děkuji", After("")))
    }

    @Test fun textThatNoLongerMatchesTheRecordMeansNoRevert() {
        val record = LastExpansion(trigger = ";dk", inserted = "Děkuji", cursorWithin = 6, cursorEnd = 6)
        // the user typed on after the expansion, so the cursor is no longer against it
        assertNull(ExpanderEngine.revertFor(record, 6, "Děkuji x", After("")))
    }

    @Test fun textAfterTheCursorThatNoLongerMatchesMeansNoRevert() {
        val record = LastExpansion(trigger = ";zj", inserted = "Dear , regards", cursorWithin = 5, cursorEnd = 5)
        assertNull(ExpanderEngine.revertFor(record, 5, "Dear ", After(" something else")))
    }

    /**
     * The cursor moved since the expansion, so the record no longer describes where the cursor
     * is — even when the text at the new position happens to match. Without this, an expansion
     * in one field could be "reverted" over identical text somewhere else entirely.
     */
    @Test fun aRecordFromAnotherCursorPositionDoesNotRevert() {
        val record = LastExpansion(trigger = ";sig", inserted = "Jan Novák", cursorWithin = 9, cursorEnd = 9)
        assertNull(ExpanderEngine.revertFor(record, 40, "Jan Novák", After("")))
    }

    /** The common case: the cursor is at the end of what was inserted, so there is nothing after
     *  it to check and nothing to pay for. */
    @Test fun theTextAfterTheCursorIsNotReadWhenTheRecordDoesNotReachIt() {
        val record = LastExpansion(trigger = ";dk", inserted = "Děkuji", cursorWithin = 6, cursorEnd = 6)
        val after = After("")
        ExpanderEngine.revertFor(record, 6, "Děkuji", after)
        assertEquals(0, after.calls)
    }

    @Test fun theTextAfterTheCursorIsNotReadWhenTheRecordIsStale() {
        val record = LastExpansion(trigger = ";zj", inserted = "Dear , regards", cursorWithin = 5, cursorEnd = 5)
        val after = After(", regards")
        ExpanderEngine.revertFor(record, 99, "Dear ", after)
        assertEquals(0, after.calls)
    }

    @Test fun theTextAfterTheCursorIsNotReadWhenWhatIsBeforeItAlreadyFails() {
        val record = LastExpansion(trigger = ";zj", inserted = "Dear , regards", cursorWithin = 5, cursorEnd = 5)
        val after = After(", regards")
        ExpanderEngine.revertFor(record, 5, "something else", after)
        assertEquals(0, after.calls)
    }
}
