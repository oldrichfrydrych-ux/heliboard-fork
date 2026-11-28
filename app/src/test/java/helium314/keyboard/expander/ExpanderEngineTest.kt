// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.expander

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * The matcher as it behaves today, pinned before it is changed.
 *
 * `ExpanderEngine` is a pure function of its arguments and has never been tested, though its own
 * KDoc says it was separated from the controller so that it could be. The tasks that follow
 * rewrite this matching path twice; this is the net under them.
 */
class ExpanderEngineTest {
    private fun snip(trigger: String, expansion: String) = Snippet(trigger, expansion)
    private val verbatim: (String) -> String = { it }

    @Test fun aTriggerAtTheEndMatchesAndReportsItsLength() {
        val snippets = listOf(snip(":btw", "by the way"))
        // the stored trigger is ":btw", so plain "btw" is not it
        assertNull(ExpanderEngine.match("hi btw", snippets, verbatim))

        val (expansion, triggerLength) = ExpanderEngine.match("hi :btw", snippets, verbatim)!!
        assertEquals("by the way", expansion.text)
        assertEquals(4, triggerLength)
    }

    @Test fun theLongestTriggerWins() {
        // both match "a :d": "d" is preceded by ":" and ":d" by a space, and neither is a letter
        val snippets = listOf(snip("d", "day"), snip(":d", "colon-day"))
        val (expansion, triggerLength) = ExpanderEngine.match("a :d", snippets, verbatim)!!
        assertEquals("colon-day", expansion.text)
        assertEquals(2, triggerLength)
    }

    @Test fun aTriggerPrecededByALetterDoesNotMatch() {
        assertNull(ExpanderEngine.match("ab:btw", listOf(snip(":btw", "by the way")), verbatim))
    }

    @Test fun aTriggerAtTheVeryStartMatches() {
        val match = ExpanderEngine.match(":btw", listOf(snip(":btw", "by the way")), verbatim)
        assertEquals("by the way", match?.first?.text)
    }

    @Test fun noSnippetsOrEmptyTextMatchNothing() {
        assertNull(ExpanderEngine.match("hi :btw", emptyList(), verbatim))
        assertNull(ExpanderEngine.match("", listOf(snip(":btw", "by the way")), verbatim))
    }

    @Test fun theCursorMarkerIsStrippedAndReportedAsAnOffsetFromTheEnd() {
        val snippets = listOf(snip(":d", "Dear {cursor},"))
        val resolve: (String) -> String = { it.replace("{cursor}", CURSOR_MARKER) }
        val (expansion, _) = ExpanderEngine.match("x :d", snippets, resolve)!!
        assertEquals("Dear ,", expansion.text)
        assertEquals(1, expansion.cursorOffsetFromEnd)
    }

    @Test fun anExpansionWithNoCursorMarkerReportsANullOffset() {
        val match = ExpanderEngine.match("x :d", listOf(snip(":d", "plain")), verbatim)
        assertNull(match?.first?.cursorOffsetFromEnd)
    }
}
