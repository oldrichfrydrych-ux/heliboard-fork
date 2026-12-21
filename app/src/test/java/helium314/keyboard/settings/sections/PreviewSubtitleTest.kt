// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.settings.sections

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The one line under the keyboard preview on the home screen. It is a pure function so that what
 * it says can be checked without a screen, and because its whole job is deciding which of three
 * facts are worth printing today.
 */
class PreviewSubtitleTest {

    @Test
    fun `all three facts, in order`() {
        assertEquals("Day · Ocean · 2 apps", previewSubtitle("Day", "Ocean", "2 apps"))
    }

    @Test
    fun `no app has a theme of its own`() {
        assertEquals("Day · Ocean", previewSubtitle("Day", "Ocean", null))
    }

    @Test
    fun `the slot has no theme yet`() {
        assertEquals("Night", previewSubtitle("Night", null, null))
    }

    /** A resource that resolved to an empty string must not leave a stray separator. */
    @Test
    fun `blank is the same as absent`() {
        assertEquals("Night · 3 apps", previewSubtitle("Night", "  ", "3 apps"))
        assertEquals("", previewSubtitle("", null, null))
    }
}
