// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.settings

import android.os.Looper
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.state.ToggleableState
import androidx.core.view.children
import helium314.keyboard.latin.R
import helium314.keyboard.latin.utils.Theme
import helium314.keyboard.settings.dialogs.ReorderDialog
import helium314.keyboard.settings.preferences.AppLanguagePreference
import helium314.keyboard.settings.preferences.PreferenceCategory
import helium314.keyboard.settings.preferences.SwitchPreference
import helium314.keyboard.settings.sections.KeyboardPreviewCard
import helium314.keyboard.theming.settings.ThemeEditorScreen
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** What a screen reader finds out about the settings. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp")
class SettingsSpokenTest {
    private val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()

    @Test fun `a setting with a switch is one stop that says whether it is on`() {
        show { Column { SwitchPreference(name = "Sound", key = "spoken_test", default = true) } }
        val switch = nodes(activity.window.decorView).single { it.config.getOrNull(SemanticsProperties.ToggleableState) != null }
        assertEquals(ToggleableState.On, switch.config[SemanticsProperties.ToggleableState])
        assertEquals(Role.Switch, switch.config[SemanticsProperties.Role])
        assertEquals("Sound", switch.words())
    }

    @Test fun `the keyboard in the preview is a picture`() {
        show { KeyboardPreviewCard() }
        val card = nodes(activity.window.decorView).first { it.config.getOrNull(SemanticsActions.OnClick) != null }
        assertEquals("${string(R.string.settings_section_theme)}, ${string(R.string.settings_preview_day)}", card.words())
    }

    @Test fun `the theme editor names a theme that came with the keyboard`() {
        show { ThemeEditorScreen { } }
        val name = string(R.string.theming_editing_theme).format(string(R.string.theme_name_light))
        assertTrue(nodes(activity.window.decorView).any { it.words() == name })
    }

    @Test fun `a heading is a heading`() {
        show { PreferenceCategory("Group") }
        assertNotNull(nodes(activity.window.decorView).first { it.words() == "Group" }.config.getOrNull(SemanticsProperties.Heading))
    }

    @Test fun `a list can be put in order without dragging`() {
        var result = emptyList<String>()
        show {
            ReorderDialog(onDismissRequest = { }, onConfirmed = { result = it }, items = listOf("a", "b", "c"),
                getKey = { it }, displayItem = { Text(it) })
        }
        assertEquals(listOf(string(R.string.tactus_spoken_down)), actions("a").map { it.label })
        assertEquals(listOf(string(R.string.tactus_spoken_up)), actions("c").map { it.label })
        actions("a").single().action()
        idle()
        actions("c").single().action()
        idle()
        dialog().first { it.words() == string(android.R.string.ok) }.config[SemanticsActions.OnClick].action!!()
        assertEquals(listOf("b", "c", "a"), result)
    }

    @Test fun `the arrow at the top goes back, not to a previous thing`() {
        show { helium314.keyboard.latin.utils.BackButton { } }
        val names = nodes(activity.window.decorView).mapNotNull { it.config.getOrNull(SemanticsProperties.ContentDescription) }
        assertEquals(listOf(listOf(string(R.string.tactus_back))), names)
    }

    @Test fun `buttons that are only a picture have a name in the language of the app`() {
        show {
            Column {
                helium314.keyboard.latin.utils.EditButton { }
                helium314.keyboard.latin.utils.DefaultButton(false) { }
                helium314.keyboard.latin.utils.ExpandButton { }
            }
        }
        val names = nodes(activity.window.decorView).mapNotNull { it.config.getOrNull(SemanticsProperties.ContentDescription)?.single() }
        assertEquals(listOf(R.string.tactus_edit, R.string.button_default, R.string.tactus_show_more).map { string(it) }, names)
    }

    @Test fun `the language of the app is chosen in the system's own list`() {
        show { AppLanguagePreference() }
        val row = nodes(activity.window.decorView).first { it.config.getOrNull(SemanticsActions.OnClick) != null }
        assertEquals("${string(R.string.tactus_app_language)}, ${string(R.string.tactus_app_language_phone)}", row.words())
        row.config[SemanticsActions.OnClick].action!!()
        val opened = assertNotNull(shadowOf(activity).nextStartedActivity)
        assertEquals(android.provider.Settings.ACTION_APP_LOCALE_SETTINGS, opened.action)
        assertEquals("package:${activity.packageName}", opened.dataString)
    }

    private fun show(content: @Composable () -> Unit) {
        activity.setContent { Theme { content() } }
        idle()
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500))
    private fun string(id: Int) = activity.getString(id)
    private fun dialog() = nodes(ShadowDialog.getLatestDialog().window!!.decorView)
    private fun actions(item: String) =
        dialog().first { it.words() == item }.config.getOrNull(SemanticsActions.CustomActions).orEmpty()

    private fun nodes(view: View): List<SemanticsNode> =
        all(view).filterIsInstance<RootForTest>().first().semanticsOwner.getAllSemanticsNodes(mergingEnabled = true)

    private fun SemanticsNode.words() = config.getOrNull(SemanticsProperties.Text)?.joinToString { it.text }

    private fun all(view: View): Sequence<View> = sequence {
        yield(view)
        if (view is ViewGroup) for (child in view.children) yieldAll(all(child))
    }
}
