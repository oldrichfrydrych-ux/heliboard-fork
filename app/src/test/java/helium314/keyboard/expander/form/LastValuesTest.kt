// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.expander.form

import android.text.InputType
import android.view.inputmethod.EditorInfo
import androidx.core.content.edit
import helium314.keyboard.ShadowInputMethodManager2
import helium314.keyboard.ShadowInputMethodService
import helium314.keyboard.ShadowLocaleManagerCompat
import helium314.keyboard.backup.BackupContents
import helium314.keyboard.expander.ExpanderShadowKeyboardSwitcher
import helium314.keyboard.expander.Snippet
import helium314.keyboard.expander.SnippetStore
import helium314.keyboard.expander.TriggerMode
import helium314.keyboard.expander.io.SnippetFile
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.DeviceProtectedUtils
import helium314.keyboard.latin.utils.prefs
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** What a field remembers from one use to the next, and everything that must keep it from doing so. */
@RunWith(RobolectricTestRunner::class)
@Config(shadows = [
    ShadowLocaleManagerCompat::class,
    ShadowInputMethodManager2::class,
    ShadowInputMethodService::class,
    ExpanderShadowKeyboardSwitcher::class,
    FormShadowHandler::class,
])
class LastValuesTest : SnippetFormHarness() {
    private val file get() = File(DeviceProtectedUtils.getFilesDir(latinIME), LastValues.FILE_NAME)
    private val answer get() = SnippetFormController.current()?.answers?.first()

    @BeforeTest fun startWithNothingRemembered() {
        LastValues.forgetAll(latinIME)
        LastValues.waitForWrites()
        snippet(";m", "Z {input last=Praha:Město}", TriggerMode.IMMEDIATE)
    }

    private fun reloadSettings() = helium314.keyboard.latin.LatinIME::class.java
        .getDeclaredMethod("loadSettings").apply { isAccessible = true }.invoke(latinIME)

    private fun use(value: String) {
        setText("")
        chainInput(";m")
        SnippetFormController.onText(value)
        done()
    }

    private fun done() {
        latinIME.insertSnippetForm(SnippetFormController.finish()!!)
        handleMessages()
    }

    private fun offered(): String? {
        setText("")
        chainInput(";m")
        return answer.also { SnippetFormController.cancel() }
    }

    @Test fun `the first time the default is offered`() = assertEquals("Praha", offered())

    @Test fun `the next time the last value is offered`() {
        use("Brno")
        assertEquals("Z Brno", text)
        assertEquals("Brno", offered())
    }

    @Test fun `it survives the keyboard's process`() {
        use("Brno")
        LastValues.waitForWrites()
        LastValues.dropCacheForTest()
        assertEquals("Brno", offered())
    }

    @Test fun `a snippet picked from the panel remembers too`() {
        insertSnippet(SnippetStore.getAll(latinIME).single())
        SnippetFormController.onText("Brno")
        done()
        assertEquals("Brno", offered())
    }

    @Test fun `Cancel remembers nothing`() {
        chainInput(";m")
        SnippetFormController.onText("Brno")
        SnippetFormController.cancel()
        assertEquals("Praha", offered())
    }

    @Test fun `nothing is remembered when nothing was inserted`() {
        chainInput(";m")
        SnippetFormController.onText("Brno")
        val result = SnippetFormController.finish()!!
        setText("something else")
        latinIME.insertSnippetForm(result)
        assertEquals("Praha", offered())
    }

    @Test fun `an emptied field forgets its value`() {
        use("Brno")
        setText("")
        chainInput(";m")
        SnippetFormController.onBackspace()
        done()
        assertEquals("Praha", offered())
    }

    @Test fun `an answer over the limit is not remembered`() {
        use("x".repeat(LastValues.MAX_LENGTH + 1))
        assertEquals("Praha", offered())
        use("x".repeat(LastValues.MAX_LENGTH))
        assertEquals(LastValues.MAX_LENGTH, offered()!!.length)
    }

    // ------- where nothing may be remembered -------

    @Test fun `nothing is remembered in incognito mode`() {
        latinIME.prefs().edit { putBoolean(Settings.PREF_ALWAYS_INCOGNITO_MODE, true) }
        reloadSettings()
        use("Brno")
        LastValues.waitForWrites()
        latinIME.prefs().edit { putBoolean(Settings.PREF_ALWAYS_INCOGNITO_MODE, false) }
        reloadSettings()
        assertFalse(file.exists() && "Brno" in file.readText())
        assertEquals("Praha", offered())
    }

    /** Read from the live field: the settings are not rebuilt when only this flag changes. */
    @Test fun `nothing is remembered where the app asks for no learning`() {
        ShadowInputMethodService.currentImeOptions = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
        use("Brno")
        ShadowInputMethodService.currentImeOptions = 0
        assertEquals("Praha", offered())
    }

    @Test fun `nothing is remembered in a password field`() {
        insertSnippet(SnippetStore.getAll(latinIME).single())
        SnippetFormController.onText("Brno")
        ShadowInputMethodService.currentInputType =
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        done()
        ShadowInputMethodService.currentInputType = InputType.TYPE_CLASS_TEXT
        assertEquals("Praha", offered())
    }

    @Test fun `a locked phone neither remembers nor offers`() {
        use("Brno")
        val keyguard = shadowOf(latinIME.getSystemService(android.app.KeyguardManager::class.java))
        keyguard.setIsDeviceLocked(true)
        assertEquals("Praha", offered())
        use("Plzeň")
        keyguard.setIsDeviceLocked(false)
        assertEquals("Brno", offered())
    }

    // ------- forgetting -------

    @Test fun `a renamed trigger keeps its values`() {
        use("Brno")
        val old = SnippetStore.getAll(latinIME).single()
        SnippetStore.upsert(latinIME, old, old.copy(trigger = ";n"))
        assertEquals(mapOf("Město" to "Brno"), LastValues.of(latinIME, ";N"))
        assertEquals(emptyMap(), LastValues.of(latinIME, ";m"))
    }

    @Test fun `deleting the snippet forgets its values`() {
        use("Brno")
        SnippetStore.delete(latinIME, SnippetStore.getAll(latinIME).single())
        LastValues.waitForWrites()
        assertFalse(file.exists() && "Brno" in file.readText())
        assertEquals(emptyMap(), LastValues.of(latinIME, ";m"))
    }

    @Test fun `a field that no longer says last forgets its value`() {
        use("Brno")
        val old = SnippetStore.getAll(latinIME).single()
        SnippetStore.upsert(latinIME, old, old.copy(expansion = "Z {input:Město}"))
        assertEquals(emptyMap(), LastValues.of(latinIME, ";m"))
    }

    @Test fun `forgetting everything leaves nothing on the disk`() {
        use("Brno")
        assertTrue(LastValues.hasAny(latinIME))
        LastValues.forgetAll(latinIME)
        LastValues.waitForWrites()
        assertFalse(file.exists())
        assertFalse(LastValues.hasAny(latinIME))
        assertEquals("Praha", offered())
    }

    // ------- staying on the phone -------

    @Test fun `no backup takes the file`() {
        for (pattern in BackupContents.everything + BackupContents.configurationOnly)
            assertFalse(LastValues.FILE_NAME.matches(pattern), pattern.pattern)
    }

    @Test fun `nothing about it is in the preferences or the export`() {
        use("Brno")
        LastValues.waitForWrites()
        assertTrue("Brno" in file.readText())
        assertFalse(latinIME.prefs().all.values.any { "Brno" in it.toString() })
        assertFalse("Brno" in SnippetFile.encode(SnippetStore.getAll(latinIME)))
    }

    /** Two snippets with one text: the value belongs to the one that was typed. */
    @Test fun `snippets with the same text keep their own values`() {
        SnippetStore.upsert(latinIME, null, Snippet(";a", "Z {input last=Praha:Město}", TriggerMode.IMMEDIATE))
        use("Brno")
        assertEquals("Brno", offered())
        assertEquals(emptyMap(), LastValues.of(latinIME, ";a"))
    }
}
