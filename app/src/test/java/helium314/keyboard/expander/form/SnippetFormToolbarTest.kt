// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.expander.form

import android.view.View
import androidx.core.view.isVisible
import helium314.keyboard.ShadowInputMethodManager2
import helium314.keyboard.ShadowInputMethodService
import helium314.keyboard.ShadowLocaleManagerCompat
import helium314.keyboard.expander.ExpanderShadowKeyboardSwitcher
import helium314.keyboard.expander.Snippet
import helium314.keyboard.latin.R
import helium314.keyboard.latin.suggestions.SuggestionStripView
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * A form takes every key that is typed, so it has to be on screen while it is open.
 *
 * It is drawn on the suggestion strip, and the toolbar covers the strip. The snippets panel is
 * opened from the toolbar, so a form picked there came up behind it: the keys went nowhere the user
 * could see until they thought of collapsing the toolbar.
 */
@RunWith(RobolectricTestRunner::class)
@Config(shadows = [
    ShadowLocaleManagerCompat::class,
    ShadowInputMethodManager2::class,
    ShadowInputMethodService::class,
    ExpanderShadowKeyboardSwitcher::class,
    FormShadowHandler::class,
])
class SnippetFormToolbarTest : SnippetFormHarness() {
    private val strip get() = suggestionStrip as SuggestionStripView
    private val words get() = strip.findViewById<View>(R.id.suggestions_strip)
    private val toolbar get() = strip.findViewById<View>(R.id.toolbar_container)

    @Test fun aFormOpenedWithTheToolbarOutIsVisible() {
        strip.setToolbarVisibility(true)

        insertSnippet(Snippet(";form", "Hello {input:Name}"))

        assertTrue(SnippetFormController.isOpen(), "the form did not open")
        assertTrue(words.isVisible, "the form is behind the toolbar")
        assertFalse(toolbar.isVisible)
    }

    @Test fun typingBringsBackAFormTheToolbarWasPulledOver() {
        insertSnippet(Snippet(";form", "Hello {input:Name}"))
        strip.setToolbarVisibility(true)

        chainInput("a")

        assertTrue(words.isVisible, "the letter went into a form nobody can see")
    }
}
