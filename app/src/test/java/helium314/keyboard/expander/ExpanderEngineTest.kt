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

    // --- immediate matching ---

    private val thanks = listOf(snip(";dk", "Děkuji", TriggerMode.IMMEDIATE))

    @Test fun anImmediateTriggerMatchesAsSoonAsItIsComplete() {
        // ";" is punctuation, so it is committed text and only "dk" is the composing word
        val match = ExpanderEngine.immediateMatch(";dk", 2, thanks, false, verbatim)!!
        assertEquals("Děkuji", match.text)
        assertEquals(1, match.committedToReplace)
        assertEquals(2, match.composingToReplace)
    }

    @Test fun aDelimiterSnippetIsNeverMatchedImmediately() {
        val delimiter = listOf(snip(";dk", "Děkuji"))
        assertNull(ExpanderEngine.immediateMatch(";dk", 2, delimiter, false, verbatim))
    }

    @Test fun anIncompleteTriggerMatchesNothing() {
        assertNull(ExpanderEngine.immediateMatch(";d", 1, thanks, false, verbatim))
    }

    /**
     * A trigger another extends does not fire — and, because a trigger only matches when the text
     * *ends* with it, it never will while the longer one exists: one more character and the
     * shorter trigger is no longer at the end. That is why the editor refuses the combination
     * outright; see [ExpanderEngine.immediateRefusalFor].
     */
    @Test fun aTriggerThatAnotherExtendsDoesNotFire() {
        val both = listOf(
            snip(";d", "day", TriggerMode.IMMEDIATE),
            snip(";date", "2026", TriggerMode.IMMEDIATE),
        )
        assertNull(ExpanderEngine.immediateMatch(";d", 1, both, false, verbatim))
    }

    @Test fun itFiresOnceTheLongerTriggerIsGone() {
        val alone = listOf(snip(";d", "day", TriggerMode.IMMEDIATE))
        assertEquals("day", ExpanderEngine.immediateMatch(";d", 1, alone, false, verbatim)?.text)
    }

    /** The blocking snippet's own mode is irrelevant: if `;date` could never be typed, it does
     *  not matter to the user which mode it was in. */
    @Test fun aDelimiterSnippetAlsoBlocksAShorterImmediateOne() {
        val mixed = listOf(
            snip(";d", "day", TriggerMode.IMMEDIATE),
            snip(";date", "2026", TriggerMode.ON_DELIMITER),
        )
        assertNull(ExpanderEngine.immediateMatch(";d", 1, mixed, false, verbatim))
    }

    /**
     * The character before the trigger must not be a letter or digit, exactly as in delimiter
     * mode. In "ab;dk" that character is "b", so it does not fire — the trigger beginning with
     * punctuation makes no difference, because the rule looks at what precedes the trigger.
     */
    @Test fun theWordBoundaryRuleStillApplies() {
        assertNull(ExpanderEngine.immediateMatch("ab;dk", 2, thanks, false, verbatim))
        assertEquals("Děkuji", ExpanderEngine.immediateMatch("ab ;dk", 2, thanks, false, verbatim)?.text)
    }

    @Test fun theCaseRuleAppliesToImmediateMatchesToo() {
        assertEquals("DĚKUJI", ExpanderEngine.immediateMatch(";DK", 2, thanks, true, verbatim)?.text)
    }

    @Test fun aTriggerEntirelyInsideTheComposingWordNeedsNoCommittedCharacters() {
        val btw = listOf(snip("btw", "by the way", TriggerMode.IMMEDIATE))
        val match = ExpanderEngine.immediateMatch("btw", 3, btw, false, verbatim)!!
        assertEquals(0, match.committedToReplace)
        assertEquals(3, match.composingToReplace)
    }

    @Test fun theCursorMarkerWorksForImmediateMatchesToo() {
        val snippets = listOf(snip(";zj", "Dear {cursor},", TriggerMode.IMMEDIATE))
        val resolve: (String) -> String = { it.replace("{cursor}", CURSOR_MARKER) }
        val match = ExpanderEngine.immediateMatch(";zj", 2, snippets, false, resolve)!!
        assertEquals("Dear ,", match.text)
        assertEquals(1, match.cursorOffsetFromEnd)
    }

    // --- what can never fire immediately, refused at save time ---

    @Test fun aTriggerEndingInASeparatorCannotBeImmediate() {
        assertEquals(ImmediateRefusal.ENDS_WITH_SEPARATOR, ExpanderEngine.immediateRefusalFor(";dk.", emptyList()))
        assertEquals(ImmediateRefusal.ENDS_WITH_SEPARATOR, ExpanderEngine.immediateRefusalFor("btw ", emptyList()))
    }

    @Test fun aTriggerAnotherExtendsCannotBeImmediate() {
        val immediate = listOf(snip(";date", "2026", TriggerMode.IMMEDIATE))
        val delimiter = listOf(snip(";date", "2026", TriggerMode.ON_DELIMITER))
        assertEquals(ImmediateRefusal.EXTENDED_BY_ANOTHER, ExpanderEngine.immediateRefusalFor(";d", immediate))
        assertEquals(ImmediateRefusal.EXTENDED_BY_ANOTHER, ExpanderEngine.immediateRefusalFor(";d", delimiter))
    }

    @Test fun anUnambiguousTriggerIsAccepted() {
        assertNull(ExpanderEngine.immediateRefusalFor(";dk", listOf(snip(";adr", "x"))))
        // a trigger does not extend itself: nothing is strictly longer than it
        assertNull(ExpanderEngine.immediateRefusalFor(";dk", listOf(snip(";dk", "x"))))
    }

    // --- A trigger another snippet already holds ------------------------------------------
    //
    // The store replaces on collision, by design, because two snippets sharing a trigger would
    // leave one of them unreachable. What the editor must not do is let the user walk into that
    // replacement without being told: saving `;dk` a second time used to delete the first one
    // with nothing said.

    @Test fun aTriggerAnotherSnippetHoldsIsReported() {
        val existing = snip(";dk", "Děkuji")
        assertEquals(existing, ExpanderEngine.duplicateTriggerIn(";dk", listOf(existing)))
    }

    /** Matching ignores case and so does uniqueness, so `;DK` would replace `;dk` just as surely. */
    @Test fun aTriggerDifferingOnlyInCaseIsReportedToo() {
        val existing = snip(";dk", "Děkuji")
        assertEquals(existing, ExpanderEngine.duplicateTriggerIn(";DK", listOf(existing)))
    }

    @Test fun aTriggerNoOtherSnippetHoldsIsAccepted() {
        assertNull(ExpanderEngine.duplicateTriggerIn(";adr", listOf(snip(";dk", "Děkuji"))))
        assertNull(ExpanderEngine.duplicateTriggerIn(";adr", emptyList<Snippet>()))
    }

    /**
     * The editor passes the other snippets, never the one being edited, so saving an unchanged
     * trigger back onto itself has to come out clean. Were it to collide with itself, editing a
     * snippet's expansion would be impossible.
     */
    @Test fun aSnippetEditedWithoutChangingItsTriggerDoesNotCollideWithItself() {
        val others = listOf(snip(";adr", "my address"))
        assertNull(ExpanderEngine.duplicateTriggerIn(";dk", others))
    }
}
