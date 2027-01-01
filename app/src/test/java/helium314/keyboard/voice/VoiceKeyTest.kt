// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.voice

import android.os.Looper
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.core.content.edit
import androidx.core.view.isVisible
import helium314.keyboard.keyboard.KeyboardSwitcher
import helium314.keyboard.latin.InputAttributes
import helium314.keyboard.latin.LatinIME
import helium314.keyboard.latin.R
import helium314.keyboard.latin.RichInputMethodManager
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.suggestions.SuggestionStripView
import helium314.keyboard.latin.utils.ToolbarKey
import helium314.keyboard.latin.utils.prefs
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.Locale
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The microphone key follows the voice keyboards that are turned on, in the opening in which the change
 * is noticed. The list is read in the background, so it used to take one more opening.
 */
@RunWith(RobolectricTestRunner::class)
@Config(shadows = [ShadowVoiceKeyboards::class])
class VoiceKeyTest {
    private val latinIME = Robolectric.setupService(LatinIME::class.java)
    private val root: View

    init {
        latinIME.prefs().edit {
            clear()
            putString(Settings.PREF_TOOLBAR_KEYS, "VOICE:true|UNDO:true") // it is behind More by default
        }
        root = KeyboardSwitcher.getInstance().onCreateInputView(latinIME, true)
        root.findViewById<SuggestionStripView>(R.id.suggestion_strip_view).setListener(latinIME, root)
        // attached, because View.post waits for that
        (root.parent as? ViewGroup)?.removeView(root)
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        activity.setContentView(FrameLayout(activity).apply { addView(root) })
    }

    @AfterTest fun tearDown() { ShadowVoiceKeyboards.enabled = emptyList() }

    /** What opening the keyboard does: ask for the list, then set up the strip without waiting for it. */
    private fun open(inputType: Int = InputType.TYPE_CLASS_TEXT) {
        RichInputMethodManager.getInstance().refreshSubtypeCaches()
        val attributes = InputAttributes(EditorInfo().also { it.inputType = inputType }, false, latinIME.packageName)
        Settings.getInstance().loadSettings(latinIME, Locale.ENGLISH, attributes)
        root.findViewById<SuggestionStripView>(R.id.suggestion_strip_view).updateVoiceKey()
    }

    private val shown: Boolean get() =
        root.findViewById<ViewGroup>(R.id.toolbar).findViewWithTag<View>(ToolbarKey.VOICE).isVisible

    /** The list arrives from another thread, so wait for it, but not forever. */
    private fun assertShown(expected: Boolean) {
        val end = System.currentTimeMillis() + 3000
        do {
            shadowOf(Looper.getMainLooper()).idle()
            if (shown == expected) return
            Thread.sleep(20)
        } while (System.currentTimeMillis() < end)
        assertEquals(expected, shown)
    }

    /** Lets a list that is still being read arrive, so that it cannot help or spoil what follows. */
    private fun settle() { Thread.sleep(300); shadowOf(Looper.getMainLooper()).idle() }

    @Test fun `the key appears and disappears in the same opening`() {
        open(); settle()
        assertShown(false)
        ShadowVoiceKeyboards.enabled = listOf("Voice")
        open()
        assertShown(true)
        ShadowVoiceKeyboards.enabled = emptyList()
        open()
        assertShown(false)
    }

    @Test fun `a password field hides the key even when a voice keyboard is just turned on`() {
        open(); settle()
        ShadowVoiceKeyboards.enabled = listOf("Voice")
        open(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD); settle()
        assertEquals(false, shown)
        open(); settle()
        assertEquals(true, shown)
    }
}
