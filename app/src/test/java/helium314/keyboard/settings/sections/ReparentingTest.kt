// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.settings.sections

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import helium314.keyboard.settings.screens.createGestureTypingSettings
import helium314.keyboard.settings.screens.gesturedata.END_DATE_EPOCH_MILLIS
import helium314.keyboard.settings.screens.gesturedata.TWO_WEEKS_IN_MILLIS
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * The gesture-data row moved off the home screen and inside gesture typing. It disappears for good
 * two weeks after 1 Jan 2027, and nobody is going to remember to check in January what the screen
 * it used to sit on looks like once it is gone.
 */
@RunWith(RobolectricTestRunner::class)
class ReparentingTest {

    @Test
    fun `gesture data row hides once the gathering window closes`() {
        assertTrue(showGestureDataRow(END_DATE_EPOCH_MILLIS - 1, haveGestureLib = true))
        assertFalse(
            showGestureDataRow(END_DATE_EPOCH_MILLIS + TWO_WEEKS_IN_MILLIS + 1, haveGestureLib = true)
        )
    }

    /**
     * The row's new parent must still be worth opening without it. Checked against the screen's
     * registered settings rather than its item list, because that is what the screen is made of
     * and it needs no change to the upstream screen to read.
     */
    @Test
    fun `gesture typing has settings of its own, so it does not empty when the row goes`() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        assertTrue(createGestureTypingSettings(ctx).isNotEmpty())
    }
}

/**
 * The one line on the old home screen that said what this keyboard is currently set up to type.
 *
 * On a bilingual phone -- this one is set up for Czech and English at once -- "cs, en" under
 * Languages is the difference between a row that names a screen and a row that answers a question.
 * The rows are built from a list now, and the first version of that list had no room for it.
 */
class EnabledLanguagesLabelTest {

    @Test
    fun `the enabled languages, in the order they are enabled`() {
        assertEquals("Czech, English (US)", enabledLanguagesLabel(listOf("Czech", "English (US)")))
    }

    @Test
    fun `one language needs no comma`() {
        assertEquals("Czech", enabledLanguagesLabel(listOf("Czech")))
    }

    /** No row is better than a row whose subtitle is an empty string with padding under it. */
    @Test
    fun `no enabled language, no subtitle`() {
        assertEquals(null, enabledLanguagesLabel(emptyList()))
    }
}
