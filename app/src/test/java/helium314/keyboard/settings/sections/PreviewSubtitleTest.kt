// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.settings.sections

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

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

/**
 * The subtitle's middle part. On a fresh install the live slot holds upstream's built-in "light",
 * and printing a preference value at someone is how a settings screen tells them it was written
 * for somebody else.
 */
@RunWith(RobolectricTestRunner::class)
class ThemeLabelTest {

    private val ctx get() = ApplicationProvider.getApplicationContext<Context>()

    @Test
    fun `a built-in theme gets its own name, not its preference value`() {
        assertEquals("Light", themeLabel(ctx, "light"))
        assertEquals("Dark", themeLabel(ctx, "dark"))
    }

    /** A theme of the user's own has no string resource, and its name is already the name. */
    @Test
    fun `a theme of the user's own keeps its name`() {
        assertEquals("Ocean at night", themeLabel(ctx, "Ocean at night"))
    }

    @Test
    fun `no theme, no label`() {
        assertEquals(null, themeLabel(ctx, null))
    }
}
