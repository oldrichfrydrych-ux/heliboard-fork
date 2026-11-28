// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.expander

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * The matcher's behaviour, pinned.
 *
 * `ExpanderEngine` is a pure function of its arguments and had never been tested, though its own
 * KDoc said it was separated from the controller so that it could be. The delimiter tests were
 * written before trigger modes existed, as the net under the two tasks that rewrite this path.
 */
class ExpanderEngineTest {
    private fun snip(trigger: String, expansion: String, mode: TriggerMode = TriggerMode.ON_DELIMITER) =
        Snippet(trigger, expansion, mode)

    private val verbatim: (String) -> String = { it }

    // --- the delimiter matcher, as it behaved before trigger modes ---

    @Test fun aTriggerAtTheEndMatchesAndReportsItsLength() {
        val snippets = listOf(snip(":btw", "by the way"))
        // the stored trigger is ":btw", so plain "btw" is not it
        assertNull(ExpanderEngine.match("hi btw", snippets, false, verbatim))

        val (expansion, triggerLength) = ExpanderEngine.match("hi :btw", snippets, false, verbatim)!!
        assertEquals("by the way", expansion.text)
        assertEquals(4, triggerLength)
    }

    @Test fun theLongestTriggerWins() {
        // both match "a :d": "d" is preceded by ":" and ":d" by a space, and neither is a letter
        val snippets = listOf(snip("d", "day"), snip(":d", "colon-day"))
        val (expansion, triggerLength) = ExpanderEngine.match("a :d", snippets, false, verbatim)!!
        assertEquals("colon-day", expansion.text)
        assertEquals(2, triggerLength)
    }

    @Test fun aTriggerPrecededByALetterDoesNotMatch() {
        assertNull(ExpanderEngine.match("ab:btw", listOf(snip(":btw", "by the way")), false, verbatim))
    }

    @Test fun aTriggerAtTheVeryStartMatches() {
        val match = ExpanderEngine.match(":btw", listOf(snip(":btw", "by the way")), false, verbatim)
        assertEquals("by the way", match?.first?.text)
    }

    @Test fun noSnippetsOrEmptyTextMatchNothing() {
        assertNull(ExpanderEngine.match("hi :btw", emptyList(), false, verbatim))
        assertNull(ExpanderEngine.match("", listOf(snip(":btw", "by the way")), false, verbatim))
    }

    @Test fun theCursorMarkerIsStrippedAndReportedAsAnOffsetFromTheEnd() {
        val snippets = listOf(snip(":d", "Dear {cursor},"))
        val resolve: (String) -> String = { it.replace("{cursor}", CURSOR_MARKER) }
        val (expansion, _) = ExpanderEngine.match("x :d", snippets, false, resolve)!!
        assertEquals("Dear ,", expansion.text)
        assertEquals(1, expansion.cursorOffsetFromEnd)
    }

    @Test fun anExpansionWithNoCursorMarkerReportsANullOffset() {
        val match = ExpanderEngine.match("x :d", listOf(snip(":d", "plain")), false, verbatim)
        assertNull(match?.first?.cursorOffsetFromEnd)
    }

    // --- case-insensitive matching, and the case rule ---

    private val address = listOf(snip(";adr", "my address"))

    @Test fun aTriggerTypedInADifferentCaseStillMatches() {
        assertEquals(";adr".length, ExpanderEngine.match("x ;ADR", address, true, verbatim)?.second)
    }

    @Test fun anExactlyMatchingTriggerExpandsVerbatim() {
        assertEquals("my address", ExpanderEngine.match("x ;adr", address, false, verbatim)?.first?.text)
    }

    @Test fun anAllCapsTriggerUpperCasesTheExpansion() {
        assertEquals("MY ADDRESS", ExpanderEngine.match("x ;ADR", address, true, verbatim)?.first?.text)
    }

    @Test fun aSingleLetterCapitalIsNotTreatedAsAllCaps() {
        val snippets = listOf(snip(";a", "my address"))
        assertEquals("My address", ExpanderEngine.match("x ;A", snippets, true, verbatim)?.first?.text)
    }

    @Test fun aLeadingCapitalCapitalisesTheExpansionWhenShiftWasPressed() {
        assertEquals("My address", ExpanderEngine.match("x ;Adr", address, true, verbatim)?.first?.text)
    }

    /** Auto-capitalisation at the start of a sentence produces the same characters as a deliberate
     *  capital, so without the shift state this would capitalise expansions nobody asked to
     *  capitalise — and for snippets that already existed, that is a behaviour change. */
    @Test fun aLeadingCapitalFromAutoCapsDoesNotCapitaliseTheExpansion() {
        assertEquals("my address", ExpanderEngine.match("x ;Adr", address, false, verbatim)?.first?.text)
    }

    @Test fun aMixedCaseTriggerExpandsVerbatim() {
        assertEquals("my address", ExpanderEngine.match("x ;aDr", address, true, verbatim)?.first?.text)
    }

    @Test fun onlyDelimiterSnippetsAreConsideredByMatch() {
        val immediate = listOf(snip(";dk", "Děkuji", TriggerMode.IMMEDIATE))
        assertNull(ExpanderEngine.match("x ;dk", immediate, false, verbatim))
    }
}
