// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.stats

import android.text.InputType
import org.junit.Before
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * What gets counted, and what does not.
 *
 * The gate tests are the ones that matter: everything else is arithmetic, but counting in a password
 * field or in incognito is the failure this feature must not have.
 */
class TypingStatsTest {

    private val today get() = TypingStatsStore.today()
    private val plainText = InputType.TYPE_CLASS_TEXT
    private val password = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD

    private fun counting() = TypingStats.onInputStarted(plainText, incognito = false)

    @Before fun clear() = TypingStats.resetForTest()

    @Test fun aGestureIsCountedAsASwipe() {
        counting()
        TypingStats.onWordCommitted(isBatchMode = true)
        TypingStats.onWordCommitted(isBatchMode = true)

        assertEquals(2, TypingStats.pendingFor(today).swipes)
        assertEquals(0, TypingStats.pendingFor(today).wordsTyped)
    }

    @Test fun aTypedWordIsCountedSeparately() {
        counting()
        TypingStats.onWordCommitted(isBatchMode = false)

        assertEquals(0, TypingStats.pendingFor(today).swipes)
        assertEquals(1, TypingStats.pendingFor(today).wordsTyped, "the denominator F3 needs")
    }

    @Test fun nothingIsCountedInAPasswordField() {
        TypingStats.onInputStarted(password, incognito = false)
        TypingStats.onWordCommitted(isBatchMode = true)
        TypingStats.onWordCommitted(isBatchMode = false)
        TypingStats.onAutocorrectReverted()
        TypingStats.onSnippetExpanded()

        assertEquals(DayCounts(today), TypingStats.pendingFor(today), "something was counted in a password field")
    }

    @Test fun nothingIsCountedInIncognito() {
        TypingStats.onInputStarted(plainText, incognito = true)
        TypingStats.onWordCommitted(isBatchMode = true)
        TypingStats.onSnippetExpanded()

        assertEquals(DayCounts(today), TypingStats.pendingFor(today), "something was counted in incognito")
    }

    /** A visible-password field is still a password field, as InputAttributes already treats it. */
    @Test fun nothingIsCountedInAVisiblePasswordField() {
        TypingStats.onInputStarted(
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
            incognito = false,
        )
        TypingStats.onWordCommitted(isBatchMode = true)

        assertEquals(0, TypingStats.pendingFor(today).swipes)
    }

    @Test fun aBackspaceRightAfterAGestureCountsAsUndone() {
        counting()
        TypingStats.onWordCommitted(isBatchMode = true)
        TypingStats.onBackspaceWordDelete()

        assertEquals(1, TypingStats.pendingFor(today).swipesUndone)
    }

    @Test fun aBackspaceAfterATypedWordDoesNot() {
        counting()
        TypingStats.onWordCommitted(isBatchMode = false)
        TypingStats.onBackspaceWordDelete()

        assertEquals(0, TypingStats.pendingFor(today).swipesUndone)
    }

    /** "Hned opravené": one word later is not the same signal. */
    @Test fun aBackspaceAWordLaterDoesNot() {
        counting()
        TypingStats.onWordCommitted(isBatchMode = true)
        TypingStats.onWordCommitted(isBatchMode = false)
        TypingStats.onBackspaceWordDelete()

        assertEquals(0, TypingStats.pendingFor(today).swipesUndone)
    }

    @Test fun oneGestureIsUndoneAtMostOnce() {
        counting()
        TypingStats.onWordCommitted(isBatchMode = true)
        TypingStats.onBackspaceWordDelete()
        TypingStats.onBackspaceWordDelete()

        assertEquals(1, TypingStats.pendingFor(today).swipesUndone, "repeated backspace counted twice")
    }

    @Test fun snippetsAreCountedBothWays() {
        counting()
        TypingStats.onSnippetExpanded()
        TypingStats.onSnippetExpanded()
        TypingStats.onSnippetReverted()
        TypingStats.onAutocorrectReverted()

        val counts = TypingStats.pendingFor(today)
        assertEquals(2, counts.snippetsExpanded)
        assertEquals(1, counts.snippetsReverted)
        assertEquals(1, counts.autocorrectsReverted)
    }

    /** A field that never says otherwise must not be counted: the gate opens, it does not default open. */
    @Test fun nothingIsCountedBeforeAnyFieldIsStarted() {
        TypingStats.onWordCommitted(isBatchMode = true)

        assertEquals(0, TypingStats.pendingFor(today).swipes, "counted before any field said it was safe")
    }
}
