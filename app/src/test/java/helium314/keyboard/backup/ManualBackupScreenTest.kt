// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.backup

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.compose.setContent
import androidx.activity.result.ActivityResult
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.core.app.ActivityOptionsCompat
import androidx.core.content.edit
import androidx.core.view.children
import androidx.test.core.app.ApplicationProvider
import helium314.keyboard.expander.Snippet
import helium314.keyboard.expander.SnippetStore
import helium314.keyboard.latin.LatinIME
import helium314.keyboard.latin.R
import helium314.keyboard.latin.utils.Theme
import helium314.keyboard.latin.utils.prefs
import helium314.keyboard.settings.Setting
import helium314.keyboard.settings.SettingsActivity
import helium314.keyboard.settings.SettingsContainer
import helium314.keyboard.settings.SettingsWithoutKey
import helium314.keyboard.settings.preferences.BackupRestorePreference
import helium314.keyboard.settings.screens.AdvancedSettingsScreen
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowDialog
import java.io.File
import java.time.Duration
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.zip.ZipFile
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** What the screen says and does while a backup is written or read back. */
@RunWith(RobolectricTestRunner::class)
class ManualBackupScreenTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private var file = File(context.cacheDir, "backup.zip")
    private val stalled = CountDownLatch(1)
    private lateinit var activity: ComponentActivity

    @BeforeTest fun setUp() {
        Robolectric.setupService(LatinIME::class.java) // which a restore and the other settings need
        SnippetStore.upsert(context, null, Snippet(";dk", "Thank you"))
    }

    @AfterTest fun tearDown() {
        stalled.countDown()
        file.delete()
        context.prefs().edit { clear() }
    }

    @Test fun `a finished backup is said to be finished`() {
        showPreference()
        backUp()
        waitFor(R.string.tactus_backup_written)
        ZipFile(file).use { assertNotNull(it.getEntry("preferences.json")) }
    }

    @Test fun `nothing is left of an older and longer file`() {
        file.writeText("an older and longer file ".repeat(10_000))
        showPreference()
        backUp()
        waitFor(R.string.tactus_backup_written)
        ZipFile(file).use { assertNotNull(it.getEntry("preferences.json")) }
        assertFalse("an older and longer file" in file.readText())
    }

    @Test fun `a backup that could not be written is not said to be finished`() {
        file = File(context.cacheDir, "no such folder/backup.zip")
        showPreference()
        backUp()
        waitUntil { texts().any { it.startsWith(context.getString(R.string.backup_error, "")) } }
        assertFalse(shows(R.string.tactus_backup_written))
    }

    @Test fun `the screen goes on while the backup is written`() {
        showPreference()
        shadowOf(context.contentResolver).registerOutputStreamSupplier(Uri.fromFile(file)) {
            stalled.await(5, TimeUnit.SECONDS)
            file.outputStream()
        }

        backUp()

        assertEquals(1, stalled.count, "test is broken")
        assertTrue(shows(R.string.tactus_encrypted_backup_working), "${texts()}")
        stalled.countDown()
        waitFor(R.string.tactus_backup_written)
        assertFalse(shows(R.string.tactus_encrypted_backup_working))
    }

    @Test fun `a restore brings the snippets back and says so`() {
        showPreference()
        backUp()
        waitFor(R.string.tactus_backup_written)
        tap(context.getString(android.R.string.ok))
        SnippetStore.upsert(context, null, Snippet(";new", "added since"))

        tap(TITLE)
        tap(context.getString(R.string.button_restore))
        waitFor(R.string.backup_restored)

        assertEquals(listOf(";dk"), SnippetStore.getAll(context).map { it.trigger })
    }

    @Test fun `the backups have a section of their own`() {
        show { AdvancedSettingsScreen { } }
        val section = texts().indexOf(context.getString(R.string.tactus_category_backup))
        val rows = listOf(R.string.backup_restore_title, R.string.auto_backup_title, R.string.tactus_encrypted_backup_title)
            .map { texts().indexOf(context.getString(it)) }
        assertTrue(section >= 0, "${texts()}")
        assertEquals(listOf(section + 1), listOf(rows.first()), "${texts()}")
        val next = texts().indexOf(context.getString(R.string.settings_category_experimental))
        assertTrue(rows == rows.sorted() && rows.last() < next, "$rows, $next")
        assertTrue(texts().indexOf(context.getString(R.string.typing_stats_title)) < section)
    }

    private fun backUp() {
        tap(TITLE)
        tap(context.getString(R.string.button_backup))
    }

    private fun showPreference() = show {
        BackupRestorePreference(Setting(context, SettingsWithoutKey.BACKUP_RESTORE, R.string.backup_restore_title) { })
    }

    private fun show(content: @Composable () -> Unit) {
        activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        SettingsActivity.settingsContainer = SettingsContainer(activity)
        val picksTheFile = object : ActivityResultRegistryOwner {
            override val activityResultRegistry = object : ActivityResultRegistry() {
                override fun <I, O> onLaunch(requestCode: Int, contract: ActivityResultContract<I, O>, input: I, options: ActivityOptionsCompat?) {
                    @Suppress("UNCHECKED_CAST")
                    dispatchResult(requestCode, ActivityResult(Activity.RESULT_OK, Intent().setData(Uri.fromFile(file))) as O)
                }
            }
        }
        activity.setContent {
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides picksTheFile) { Theme { content() } }
        }
        idle()
        val root = activity.findViewById<View>(android.R.id.content)
        root.measure(
            View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(9000, View.MeasureSpec.EXACTLY),
        )
        root.layout(0, 0, 1080, 9000)
        idle()
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))

    private fun tap(text: String) {
        val node = nodes().lastOrNull { text in it.texts() && SemanticsActions.OnClick in it.config }
            ?: error("no \"$text\" to tap in ${texts()}")
        node.config[SemanticsActions.OnClick].action!!()
        idle()
    }

    private fun waitFor(id: Int) = waitUntil { shows(id) }

    private fun waitUntil(condition: () -> Boolean) {
        val end = System.currentTimeMillis() + 20_000
        while (!condition()) {
            check(System.currentTimeMillis() < end) { "timed out, showing ${texts()}" }
            Thread.sleep(20)
            idle()
        }
    }

    private fun shows(id: Int) = context.getString(id) in texts()
    private fun texts() = nodes().flatMap { it.texts() }
    private fun SemanticsNode.texts() = config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }

    /** Everything on the screen, dialogs last. Each dialog is a window of its own. */
    private fun nodes(): List<SemanticsNode> {
        val windows = listOf(activity.window) + ShadowDialog.getShownDialogs().filter { it.isShowing }.mapNotNull { it.window }
        return windows.mapNotNull { composeRoot(it.decorView) }
            .flatMap { it.semanticsOwner.getAllSemanticsNodes(mergingEnabled = true) }
    }

    private fun composeRoot(view: View): RootForTest? = view as? RootForTest
        ?: (view as? ViewGroup)?.children?.firstNotNullOfOrNull { composeRoot(it) }

    private val TITLE get() = context.getString(R.string.backup_restore_title)
}
