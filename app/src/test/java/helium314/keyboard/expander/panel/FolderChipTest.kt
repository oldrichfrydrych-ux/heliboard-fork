// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.expander.panel

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import androidx.test.core.app.ApplicationProvider
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** That a folder chip can be hit, read, and told apart from the others -- by eye and by TalkBack. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "xxhdpi") // three pixels to a dp: a size given in pixels is a third of itself
class FolderChipTest {

    private val context: Context get() = ApplicationProvider.getApplicationContext()

    private fun chip(selected: Boolean, color: Int = Color.WHITE): TextView =
        FolderChip.create(context, "Work", selected, color, null) { }

    @Test fun itIsAtLeast48DpEachWay() {
        val dp = context.resources.displayMetrics.density
        val chip = FolderChip.create(context, "a", false, Color.WHITE, null) { }
        chip.measure(0, 0)
        assertTrue(chip.measuredHeight >= 48 * dp, "${chip.measuredHeight / dp} dp high")
        assertTrue(chip.measuredWidth >= 48 * dp, "${chip.measuredWidth / dp} dp wide")
    }

    @Test fun itTakesTheKeyboardsTextColour() {
        assertEquals(Color.CYAN, chip(selected = false, color = Color.CYAN).currentTextColor)
        assertEquals(1f, chip(selected = false).alpha, "fading the text takes its contrast away")
    }

    @Test fun theChosenOneSaysSo() {
        assertTrue(chip(selected = true).isSelected)
        assertFalse(chip(selected = false).isSelected)
        assertNull(chip(selected = false).background)
    }

    @Test fun theChosenOneIsReadableWhateverTheTheme() {
        for (color in listOf(Color.WHITE, Color.BLACK, Color.GRAY, Color.RED, Color.CYAN, 0xFF6750A4.toInt())) {
            val chip = chip(selected = true, color = color)
            val fill = ((chip.background as InsetDrawable).drawable as GradientDrawable).color!!.defaultColor
            assertEquals(color, fill)
            val contrast = ColorUtils.calculateContrast(chip.currentTextColor, fill)
            assertTrue(contrast >= 4.5, "contrast $contrast on ${Integer.toHexString(color)}")
        }
    }
}
