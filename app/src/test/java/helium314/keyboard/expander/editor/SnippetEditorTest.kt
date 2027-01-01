// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.expander.editor

import android.content.Context
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.AnnotatedString
import androidx.core.content.edit
import androidx.core.view.children
import androidx.test.core.app.ApplicationProvider
import helium314.keyboard.expander.Snippet
import helium314.keyboard.expander.SnippetStore
import helium314.keyboard.latin.R
import helium314.keyboard.latin.utils.Theme
import helium314.keyboard.latin.utils.prefs
import helium314.keyboard.settings.SettingsRequest
import helium314.keyboard.settings.screens.ExpanderScreen
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import java.time.Duration
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The editor, opened the way the keyboard and the list open it. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE) // text has to have a real width here
@Config(qualifiers = "w411dp-h891dp")
class SnippetEditorTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var activity: ComponentActivity

    @AfterTest fun clear() = context.prefs().edit { clear() }

    @Test fun `a new snippet is written with the buttons and saved as the text it always was`() {
        show(SettingsRequest.NewSnippet("Hello "))
        assertTrue(string(R.string.tactus_editor_new) in texts())
        assertFalse(enabled(R.string.save), "there is no abbreviation yet")
        write(R.string.tactus_editor_trigger, ";h")
        tap(R.string.tactus_insert_question)
        write(R.string.tactus_insert_question_label, "Name")
        tap(R.string.tactus_insert_confirm)
        tap(R.string.tactus_chip_cursor)
        tap(R.string.save)
        assertEquals(listOf(Snippet(";h", "Hello {input:Name}{cursor}")), SnippetStore.getAll(context))
        assertFalse(string(R.string.tactus_editor_new) in texts(), "the editor stayed open")
    }

    @Test fun `the pencil opens its snippet, with chips and a preview`() {
        SnippetStore.upsert(context, null, Snippet(";h", "Hello {input:Name}."))
        show(SettingsRequest.EditSnippet(";h"))
        assertTrue(string(R.string.expander_edit_snippet) in texts())
        assertTrue("Hello Name." in texts(), "no preview in ${texts()}")
        assertFalse(texts().any { "{input" in it }, "the text is shown with its braces")
    }

    @Test fun `closing asks only when something would be lost`() {
        SnippetStore.upsert(context, null, Snippet(";h", "Hello"))
        show(SettingsRequest.EditSnippet(";h"))
        tapDescribed(R.string.dialog_close)
        assertFalse(string(R.string.expander_edit_snippet) in texts(), "the editor stayed open")

        show(SettingsRequest.EditSnippet(";h"))
        write(R.string.tactus_editor_trigger, ";hello")
        activity.onBackPressedDispatcher.onBackPressed()
        idle()
        assertTrue(string(R.string.tactus_editor_discard_question) in texts(), "${texts()}")
        tap(R.string.tactus_editor_discard)
        assertEquals(";h", SnippetStore.getAll(context).single().trigger)
    }

    @Test fun `deleting asks first`() {
        SnippetStore.upsert(context, null, Snippet(";h", "Hello"))
        show(SettingsRequest.EditSnippet(";h"))
        tapDescribed(R.string.delete)
        assertEquals(1, SnippetStore.getAll(context).size)
        tap(R.string.delete)
        assertEquals(0, SnippetStore.getAll(context).size)
    }

    @Test fun `an abbreviation that is taken cannot be saved, and is said why`() {
        SnippetStore.upsert(context, null, Snippet(";h", "Hello"))
        show(SettingsRequest.NewSnippet("Hi"))
        write(R.string.tactus_editor_trigger, ";H")
        assertFalse(enabled(R.string.save))
        assertTrue(texts().any { it == context.getString(R.string.expander_duplicate_trigger_error, "Hello") }, "${texts()}")
    }

    @Test fun `the list keeps its button at the bottom and names the placeholders`() {
        SnippetStore.upsert(context, null, Snippet(";h", "Hello {input:Name}."))
        show(null)
        val add = described(R.string.expander_add_snippet).boundsInRoot
        assertTrue(add.top > activity.window.decorView.height / 2, "the button is at $add")
        assertTrue("Hello Name." in texts(), "${texts()}")
        described(R.string.tactus_show_menu)
    }

    private fun show(request: SettingsRequest?) {
        activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        activity.setContent { Theme { ExpanderScreen(onClickBack = { }, request = request) } }
        idle()
    }

    private fun string(id: Int) = context.getString(id)
    private fun button(id: Int) = nodes().last { string(id) in it.texts() && SemanticsActions.OnClick in it.config }
    private fun enabled(id: Int) = SemanticsProperties.Disabled !in button(id).config

    private fun tap(id: Int) = click(button(id))
    private fun tapDescribed(id: Int) = click(described(id))
    private fun described(id: Int) = nodes().last {
        string(id) in it.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() && SemanticsActions.OnClick in it.config
    }

    private fun click(node: SemanticsNode) {
        node.config[SemanticsActions.OnClick].action!!.invoke()
        idle()
    }

    private fun write(label: Int, text: String) {
        nodes().last { string(label) in it.texts() && SemanticsActions.SetText in it.config }
            .config[SemanticsActions.SetText].action!!.invoke(AnnotatedString(text))
        idle()
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
    private fun texts() = nodes().flatMap { it.texts() }
    private fun SemanticsNode.texts() = config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } +
        listOfNotNull(config.getOrNull(SemanticsProperties.EditableText)?.text)

    private fun nodes(): List<SemanticsNode> {
        val windows = listOf(activity.window) +
            ShadowDialog.getShownDialogs().filter { it.isShowing }.mapNotNull { it.window }
        return windows.mapNotNull { composeRoot(it.decorView) }
            .flatMap { it.semanticsOwner.getAllSemanticsNodes(mergingEnabled = true) }
    }

    private fun composeRoot(view: View): RootForTest? = view as? RootForTest
        ?: (view as? ViewGroup)?.children?.firstNotNullOfOrNull { composeRoot(it) }
}
