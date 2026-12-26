// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.expander.form

import android.widget.FrameLayout
import helium314.keyboard.ShadowInputMethodManager2
import helium314.keyboard.ShadowInputMethodService
import helium314.keyboard.ShadowLocaleManagerCompat
import helium314.keyboard.expander.ExpanderShadowKeyboardSwitcher
import helium314.keyboard.expander.Snippet
import helium314.keyboard.expander.SnippetStore
import helium314.keyboard.expander.TriggerMode
import helium314.keyboard.expander.chip.SnippetChipView
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A snippet kept to some apps, typed in one of them and in another one. */
@RunWith(RobolectricTestRunner::class)
@Config(shadows = [
    ShadowLocaleManagerCompat::class,
    ShadowInputMethodManager2::class,
    ShadowInputMethodService::class,
    ExpanderShadowKeyboardSwitcher::class,
    FormShadowHandler::class,
])
class SnippetAppsInputTest : SnippetFormHarness() {

    private fun limited(trigger: String, expansion: String, mode: TriggerMode) {
        SnippetStore.setEnabled(latinIME, true)
        SnippetStore.upsert(latinIME, null, Snippet(trigger, expansion, mode, apps = setOf("mail")))
    }

    private fun typeIn(app: String, typed: String) {
        ShadowInputMethodService.currentPackageName = app
        chainInput(typed)
    }

    @Test fun `an immediate snippet expands in its app`() {
        limited(";dk", "Děkuji", TriggerMode.IMMEDIATE)
        typeIn("mail", ";dk")
        assertEquals("Děkuji", text)
    }

    @Test fun `an immediate snippet stays as typed in another app`() {
        limited(";dk", "Děkuji", TriggerMode.IMMEDIATE)
        typeIn("chat", ";dk")
        assertEquals(";dk", text)
    }

    @Test fun `a delimiter snippet expands in its app`() {
        limited(";dk", "Děkuji", TriggerMode.ON_DELIMITER)
        typeIn("mail", ";dk ")
        assertEquals("Děkuji ", text)
    }

    @Test fun `a delimiter snippet stays as typed in another app`() {
        limited(";dk", "Děkuji", TriggerMode.ON_DELIMITER)
        typeIn("chat", ";dk ")
        assertEquals(";dk ", text)
    }

    @Test fun `a form does not open in another app`() {
        limited(";zj", "Zjištění {input:Číslo}", TriggerMode.IMMEDIATE)
        typeIn("chat", ";zj")
        assertFalse(SnippetFormController.isOpen())
    }

    @Test fun `a form opens in its app`() {
        limited(";zj", "Zjištění {input:Číslo}", TriggerMode.IMMEDIATE)
        typeIn("mail", ";zj")
        assertTrue(SnippetFormController.isOpen())
    }

    /** `;d` could never fire while `;dk` starts with it, but here `;dk` does not exist. */
    @Test fun `a limited snippet does not hold back a shorter one in another app`() {
        limited(";dk", "Děkuji", TriggerMode.IMMEDIATE)
        snippet(";d", "Dobrý den", TriggerMode.IMMEDIATE)
        typeIn("chat", ";d")
        assertEquals("Dobrý den", text)
    }

    @Test fun `a limited snippet works anywhere as a part of another`() {
        limited(";podpis", "Olda", TriggerMode.IMMEDIATE)
        snippet(";sp", "S pozdravem {snippet:;podpis}", TriggerMode.IMMEDIATE)
        typeIn("chat", ";sp")
        assertEquals("S pozdravem Olda", text)
    }

    @Test fun `the chip is offered in its app only`() {
        limited(";dkuji", "Děkuji", TriggerMode.IMMEDIATE)
        typeIn("mail", ";dk")
        assertNotNull(SnippetChipView.create(latinIME, FrameLayout(latinIME), true))
        ShadowInputMethodService.currentPackageName = "chat"
        assertNull(SnippetChipView.create(latinIME, FrameLayout(latinIME), true))
    }
}
