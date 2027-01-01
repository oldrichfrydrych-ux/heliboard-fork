// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.expander.settings

import android.content.Context
import android.net.Uri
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
import androidx.core.content.edit
import androidx.core.view.children
import androidx.test.core.app.ApplicationProvider
import helium314.keyboard.backup.AutoBackup
import helium314.keyboard.expander.Snippet
import helium314.keyboard.expander.SnippetStore
import helium314.keyboard.latin.R
import helium314.keyboard.latin.utils.Theme
import helium314.keyboard.latin.utils.prefs
import helium314.keyboard.settings.screens.ExpanderScreen
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import java.time.Duration
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The list of snippets in the settings: what a row shows, and what is said when it cannot be read. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE) // text has to have a real width here
class ExpanderScreenTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var activity: ComponentActivity

    @AfterTest fun clear() = context.prefs().edit { clear() }

    @Test fun `a long text leaves room for the pencil`() {
        SnippetStore.upsert(context, null, Snippet(";long", "a sentence that goes on ".repeat(20)))
        show()
        val pencil = nodes(merged = false).single { it.describedAs(R.string.expander_edit_snippet) }
        assertTrue(pencil.boundsInRoot.width >= 20f, "the pencil is ${pencil.boundsInRoot}")
    }

    @Test fun `a row shows the name and the folder`() {
        SnippetStore.upsert(context, null, Snippet(";adr", "my address", name = "Home", folder = "Private"))
        show()
        assertTrue(texts().any { "Home" in it }, "${texts()}")
        assertTrue(texts().any { "Private" in it }, "${texts()}")
    }

    @Test fun `what cannot be read is said inside the list and not over the title bar`() {
        unreadable()
        show()
        val warning = nodes(merged = false).single { context.getString(R.string.expander_unreadable_warning) in it.texts() }
        val note = nodes(merged = false).single { context.getString(R.string.expander_backup_note) in it.texts() }
        val title = nodes(merged = false).first { context.getString(R.string.settings_screen_expander) in it.texts() }
        assertTrue(warning.boundsInRoot.top >= title.boundsInRoot.bottom, "the warning lies over the title")
        assertTrue(warning.boundsInRoot.bottom <= note.boundsInRoot.top, "the warning is not the first thing said")
    }

    @Test fun `starting again asks first and then empties the list`() {
        unreadable()
        show()

        tap(R.string.tactus_snippets_start_again)
        assertTrue(SnippetStore.isUnreadable(context), "it did not ask")
        tap(R.string.tactus_snippets_start_again) // the button of the question

        assertFalse(SnippetStore.isUnreadable(context))
        assertFalse(context.getString(R.string.expander_unreadable_warning) in texts())
        assertEquals(emptyList(), SnippetStore.getAll(context))
    }

    @Test fun `that nothing backs the snippets up is said where they are`() {
        show()
        assertFalse(context.getString(R.string.tactus_snippets_no_backup) in texts(), "there is nothing to lose yet")
        SnippetStore.upsert(context, null, Snippet(";dk", "Thank you"))
        show()
        assertTrue(context.getString(R.string.tactus_snippets_no_backup) in texts(), "${texts()}")
        assertTrue(context.getString(R.string.tactus_backup_choose_folder) in texts(), "${texts()}")
    }

    @Test fun `a backup that works is not mentioned and one that fails is`() {
        SnippetStore.upsert(context, null, Snippet(";dk", "Thank you"))
        AutoBackup.setFolder(context, Uri.parse("content://folder"))
        show()
        assertFalse(context.getString(R.string.tactus_backup_choose_folder) in texts())
        AutoBackup.recordError(context, "the folder is gone")
        show()
        assertTrue(context.getString(R.string.auto_backup_failed, "the folder is gone") in texts(), "${texts()}")
        assertTrue(context.getString(R.string.tactus_backup_choose_folder) in texts())
    }

    private fun unreadable() =
        context.prefs().edit { putString("text_expander_snippets_json", """[{"trigger":";dk","exp""") }

    private fun show() {
        activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        activity.setContent { Theme { ExpanderScreen(onClickBack = { }) } }
        idle()
    }

    /** The last one on the screen, which is the one in the dialog when there is a dialog. */
    private fun tap(id: Int) {
        val node = nodes(merged = true)
            .last { context.getString(id) in it.texts() && SemanticsActions.OnClick in it.config }
        node.config[SemanticsActions.OnClick].action!!.invoke()
        idle()
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))

    private fun texts() = nodes(merged = true).flatMap { it.texts() }
    private fun SemanticsNode.texts() = config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }
    private fun SemanticsNode.describedAs(id: Int) =
        context.getString(id) in config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()

    private fun nodes(merged: Boolean): List<SemanticsNode> {
        val windows = listOf(activity.window) +
            ShadowDialog.getShownDialogs().filter { it.isShowing }.mapNotNull { it.window }
        return windows.mapNotNull { composeRoot(it.decorView) }
            .flatMap { it.semanticsOwner.getAllSemanticsNodes(mergingEnabled = merged) }
    }

    private fun composeRoot(view: View): RootForTest? = view as? RootForTest
        ?: (view as? ViewGroup)?.children?.firstNotNullOfOrNull { composeRoot(it) }
}
