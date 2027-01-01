// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.expander.editor

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import helium314.keyboard.expander.Snippet
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The preview under the text: what would be inserted, with a name where an answer will be. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "cs")
class SnippetPreviewTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private fun parts(text: String, others: List<Snippet> = emptyList()) = SnippetPreview.of(context, text, others)
    private fun shown(text: String, others: List<Snippet> = emptyList()) = parts(text, others).joinToString("") { it.text }

    @Test fun `questions show their name, marked`() {
        val parts = parts("Dobrý den, {input:Jméno}.")
        assertEquals("Dobrý den, Jméno.", parts.joinToString("") { it.text })
        assertEquals(listOf("Jméno"), parts.filter { it.isAsked }.map { it.text })
        assertEquals("Petr", shown("{input=Petr:Jméno}"))
    }

    @Test fun `a choice shows its first option`() = assertEquals("v 9:00", shown("v {choice:9:00|13:00}"))

    @Test fun `a date is today's`() =
        assertEquals(SimpleDateFormat("d. M. yyyy", Locale.getDefault()).format(Date()), shown("{date}"))

    @Test fun `a sum is worked out when it can be`() {
        assertEquals("500", shown("{calc:2*250}"))
        assertEquals("2 = 500", shown("{input=2:Počet} = {calc:Počet*250}"))
        assertTrue(parts("{input:Počet}{calc:Počet*250}").last().isAsked)
    }

    @Test fun `the clipboard is not read for it`() {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("", "tajné"))
        val others = listOf(Snippet(";c", "z {clipboard}"))
        assertEquals("Obsah schránky", shown("{clipboard}"))
        assertEquals("z Obsah schránky", shown("{snippet:;c}", others))
    }

    @Test fun `the place of the cursor takes no room, and a wrong pattern is shown as written`() {
        assertEquals("ab", shown("a{cursor}b"))
        assertEquals("{date:bbbq}", shown("{date:bbbq}"))
    }
}
