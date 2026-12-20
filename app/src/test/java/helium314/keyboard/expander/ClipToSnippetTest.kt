// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.expander

import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The rule for when a clipboard entry offers to become a snippet, and the holder that carries its
 * text to the settings activity (F8).
 *
 * Both live in one object precisely so they can be tested here: the clipboard list and the
 * settings screen themselves are not reachable from a unit test — the first needs a keyboard, the
 * second is Compose, which this project has no test dependencies for.
 */
class ClipToSnippetTest {

    // The holder is process-wide, like the stores beside it, so a leftover from one test would
    // otherwise be read by the next.
    @BeforeTest
    fun reset() = ClipToSnippet.forget()

    @Test
    fun `offers for a text entry when the expander is on and the store is writable`() =
        assertTrue(ClipToSnippet.offers("ahoj", null, true, true))

    @Test
    fun `does not offer when the expander is off`() =
        assertFalse(ClipToSnippet.offers("ahoj", null, false, true))

    @Test
    fun `does not offer for an entry with a filename`() =
        assertFalse(ClipToSnippet.offers("popisek", "clip_1.png", true, true))

    @Test
    fun `does not offer for an entry with no text`() =
        assertFalse(ClipToSnippet.offers(null, null, true, true))

    @Test
    fun `does not offer for an entry that is only whitespace`() =
        assertFalse(ClipToSnippet.offers("   \n ", null, true, true))

    // A store whose stored JSON did not parse refuses every write, so the dialog's Save would
    // close on nothing saved -- the spec's own anti-goal, an action that cannot do anything. The
    // settings screen hides its own Add button in that state for the same reason.
    @Test
    fun `does not offer when the snippet store cannot be written`() =
        assertFalse(ClipToSnippet.offers("ahoj", null, true, false))

    @Test
    fun `take returns what was offered`() {
        ClipToSnippet.offer("ahoj")
        assertEquals("ahoj", ClipToSnippet.take())
    }

    @Test
    fun `take empties the holder`() {
        ClipToSnippet.offer("ahoj")
        ClipToSnippet.take()
        assertNull(ClipToSnippet.take())
    }

    @Test
    fun `take is null when nothing was offered`() = assertNull(ClipToSnippet.take())

    @Test
    fun `the second offer wins`() {
        ClipToSnippet.offer("první")
        ClipToSnippet.offer("druhý")
        assertEquals("druhý", ClipToSnippet.take())
        assertNull(ClipToSnippet.take())
    }

    @Test
    fun `a blank offer is ignored`() {
        ClipToSnippet.offer("   ")
        assertNull(ClipToSnippet.take())
    }

    @Test
    fun `a long entry is handed over whole`() {
        val long = "a".repeat(200_000)
        ClipToSnippet.offer(long)
        assertEquals(long, ClipToSnippet.take())
    }

    @Test
    fun `forget empties the holder`() {
        ClipToSnippet.offer("ahoj")
        ClipToSnippet.forget()
        assertNull(ClipToSnippet.take())
    }
}
