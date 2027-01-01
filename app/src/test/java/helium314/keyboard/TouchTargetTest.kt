// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard

import android.content.Context
import android.view.ContextThemeWrapper
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import androidx.core.view.children
import androidx.core.view.isVisible
import helium314.keyboard.expander.form.FormShadowHandler
import helium314.keyboard.expander.form.SnippetFormController
import helium314.keyboard.expander.form.SnippetFormHarness
import helium314.keyboard.expander.form.SnippetFormView
import helium314.keyboard.expander.Snippet
import helium314.keyboard.expander.TriggerMode
import helium314.keyboard.latin.R
import helium314.keyboard.latin.utils.dpToPx
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * That what is tapped is as large as a finger: 48 dp wide, and as high as the strip or the row it is
 * in. The strip itself is 40 dp high.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE) // text has to have a real width here
@Config(shadows = [ShadowInputMethodManager2::class, ShadowInputMethodService::class, FormShadowHandler::class])
class TouchTargetTest : SnippetFormHarness() {
    private val context: Context = ContextThemeWrapper(latinIME, R.style.KeyboardTheme_Rounded_Base)
    private val strip = 40.dpToPx(latinIME.resources)

    @Test fun `the buttons of a form`() {
        snippet(";q", "{input:Name} {choice:a|b}", TriggerMode.IMMEDIATE)
        insertSnippet(Snippet(";q", "{input:Name} {choice:a|b}"))
        assertTrue(SnippetFormController.isOpen(), "test is broken")
        checkForm()
        SnippetFormController.next()
        checkForm()
    }

    @Test fun `closing the suggested clip`() {
        val view = LayoutInflater.from(context).inflate(R.layout.clipboard_suggestion, FrameLayout(context), false)
        view.findViewById<TextView>(R.id.clipboard_suggestion_text).text = "a text that was copied ".repeat(5)
        lay(view, strip)
        assertBigEnough(view.findViewById(R.id.clipboard_suggestion_close), strip)
    }

    @Test fun `making a snippet of a clip`() {
        val view = LayoutInflater.from(context).inflate(R.layout.clipboard_entry_key, FrameLayout(context), false)
        view.findViewById<TextView>(R.id.clipboard_entry_text_content).text = "copied"
        val button = view.findViewById<View>(R.id.clipboard_entry_to_snippet).apply { isVisible = true }
        view.measure(exactly(360.dpToPx(context.resources)), View.MeasureSpec.UNSPECIFIED)
        view.layout(0, 0, view.measuredWidth, view.measuredHeight)
        assertBigEnough(button, view.height)
    }

    private fun checkForm() {
        val row = SnippetFormView.create(latinIME, FrameLayout(context))!!
        lay(row, strip)
        val buttons = row.all().filter { it.hasOnClickListeners() }
        assertTrue(buttons.size >= 3, "test is broken")
        buttons.forEach { assertBigEnough(it, strip) }
    }

    private fun assertBigEnough(view: View, height: Int) {
        val name = (view as? TextView)?.text ?: view.contentDescription
        assertTrue(view.width >= 48.dpToPx(context.resources), "$name is ${view.width} wide")
        assertEquals(height, view.height, "$name is not as high as the row")
    }

    private fun lay(view: View, height: Int) {
        view.measure(exactly(360.dpToPx(context.resources)), exactly(height))
        view.layout(0, 0, view.measuredWidth, view.measuredHeight)
    }

    private fun exactly(size: Int) = View.MeasureSpec.makeMeasureSpec(size, View.MeasureSpec.EXACTLY)

    private fun View.all(): List<View> =
        listOf(this) + ((this as? ViewGroup)?.children?.toList().orEmpty()).flatMap { it.all() }
}
