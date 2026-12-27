// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.voice

import android.content.Context
import android.content.Intent
import android.os.Looper
import android.provider.Settings.ACTION_INPUT_METHOD_SETTINGS
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodInfo
import android.view.inputmethod.InputMethodManager
import android.view.inputmethod.InputMethodSubtype
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.core.view.children
import androidx.test.core.app.ApplicationProvider
import helium314.keyboard.latin.LatinIME
import helium314.keyboard.latin.R
import helium314.keyboard.latin.utils.Theme
import helium314.keyboard.settings.SettingsActivity
import helium314.keyboard.settings.SettingsContainer
import helium314.keyboard.settings.screens.ToolbarScreen
import helium314.keyboard.voice.settings.VOICE_INPUT_SETTING
import helium314.keyboard.voice.settings.openKeyboardList
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowInputMethodManager
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(shadows = [ShadowVoiceKeyboards::class])
class VoiceInputTest {
    private val context get() = ApplicationProvider.getApplicationContext<Context>()

    @AfterTest fun tearDown() { ShadowVoiceKeyboards.enabled = emptyList() }

    private fun enable(vararg names: String) { ShadowVoiceKeyboards.enabled = names.toList() }
    private fun summary() = VoiceInput.describe(context)

    @Test fun `without a voice keyboard it says why the key is missing`() {
        assertEquals(context.getString(R.string.voice_input_none), summary())
    }

    @Test fun `one voice keyboard is named`() {
        enable("Offline Voice")
        assertEquals("The microphone key opens Offline Voice.", summary())
    }

    @Test fun `with several, the one the key opens comes first and the rest are named too`() {
        enable("Google", "Offline Voice", "Third")
        assertEquals("The microphone key opens Google.\nAlso turned on: Offline Voice, Third", summary())
    }

    @Test fun `a keyboard without a name is shown by its package`() {
        enable("")
        assertEquals("The microphone key opens voice.app0.", summary())
    }

    @Test fun `search finds the row by what a person would call it`() {
        val settings = SettingsContainer(context)
        for (term in listOf("voice", "microphone", "dictation"))
            assertTrue(settings.filter(term).any { it.key == VOICE_INPUT_SETTING }, term)
    }

    @Test fun `the row is on the screen`() {
        enable("Google", "Offline Voice")
        Robolectric.setupService(LatinIME::class.java)
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        SettingsActivity.settingsContainer = SettingsContainer(activity)
        activity.setContent { Theme { ToolbarScreen { } } }
        shadowOf(Looper.getMainLooper()).idle()
        val root = activity.findViewById<View>(android.R.id.content)
        root.measure(
            View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(9000, View.MeasureSpec.EXACTLY),
        )
        root.layout(0, 0, 1080, 9000)
        shadowOf(Looper.getMainLooper()).idle()
        val shown = composeRoot(root)!!.semanticsOwner.getAllSemanticsNodes(mergingEnabled = false)
            .flatMap { it.config.getOrNull(SemanticsProperties.Text).orEmpty() }.map { it.text }
        assertTrue(VoiceInput.describe(context) in shown, "$shown")
    }

    private fun composeRoot(view: View): RootForTest? = view as? RootForTest
        ?: (view as? ViewGroup)?.children?.firstNotNullOfOrNull { composeRoot(it) }

    @Test fun `the button opens the system list of keyboards`() {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        openKeyboardList(activity)
        val started: Intent = shadowOf(activity).nextStartedActivity
        assertEquals(ACTION_INPUT_METHOD_SETTINGS, started.action)
    }
}

@Implements(InputMethodManager::class)
class ShadowVoiceKeyboards : ShadowInputMethodManager() {
    // the first two as in ShadowInputMethodManager2, which is final
    @Implementation
    override fun getInputMethodList() = listOf(InputMethodInfo("helium314.keyboard", "LatinIME", "HeliBoard", null))
    @Implementation
    override fun getCurrentInputMethodSubtype() : InputMethodSubtype =
        InputMethodSubtype.InputMethodSubtypeBuilder().setSubtypeLocale("en").build()
    @Implementation
    fun getShortcutInputMethodsAndSubtypes(): Map<InputMethodInfo, List<InputMethodSubtype>> {
        val voice = InputMethodSubtype.InputMethodSubtypeBuilder().setSubtypeMode("voice").build()
        // two subtypes each: a keyboard must still be named once
        return enabled.withIndex().associate { (i, name) ->
            InputMethodInfo("voice.app$i", "Voice", name, null) to listOf(voice, voice)
        }
    }

    companion object {
        var enabled = emptyList<String>()
    }
}
