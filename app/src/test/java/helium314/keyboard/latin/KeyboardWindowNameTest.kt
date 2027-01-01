// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin

import android.view.WindowManager
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.util.ReflectionHelpers
import kotlin.test.Test
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
class KeyboardWindowNameTest {
    /**
     * A window without a name is called by the first text a screen reader comes across in it, which
     * was the system's own "Back" below the keys.
     */
    @Test fun `a screen reader has a name for the keyboard from the start`() {
        val keyboard = Robolectric.setupService(LatinIME::class.java)
        val window = keyboard.window.window!!.attributes
        val name = ReflectionHelpers.getField<CharSequence?>(window, "accessibilityTitle")
        assertEquals(keyboard.getString(R.string.english_ime_name), name?.toString())
        assertEquals(WindowManager.LayoutParams.TYPE_INPUT_METHOD, window.type)
    }
}
