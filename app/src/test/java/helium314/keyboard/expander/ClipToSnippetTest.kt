// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.expander

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** When an entry of the clipboard history offers to become a snippet (F8). */
class ClipToSnippetTest {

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
}
