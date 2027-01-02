// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.backup

import android.content.Context
import android.net.Uri
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.compose.setContent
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
import androidx.compose.ui.text.AnnotatedString
import androidx.core.app.ActivityOptionsCompat
import androidx.core.content.edit
import androidx.core.view.children
import androidx.test.core.app.ApplicationProvider
import helium314.keyboard.latin.LatinIME
import helium314.keyboard.latin.R
import helium314.keyboard.latin.utils.Theme
import helium314.keyboard.latin.utils.prefs
import helium314.keyboard.settings.Setting
import helium314.keyboard.settings.SettingsActivity
import helium314.keyboard.settings.SettingsContainer
import helium314.keyboard.settings.screens.AdvancedSettingsScreen
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowDialog
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.Duration
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The way from the row in the settings to a file, and back: what is tapped, typed and shown. */
@RunWith(RobolectricTestRunner::class)
class EncryptedBackupScreenTest {
    private val context get() = ApplicationProvider.getApplicationContext<Context>()
    private val file by lazy { File(context.cacheDir, "words.tactusbak") }
    private val history by lazy {
        File(context.filesDir, "UserHistoryDictionary.cs/UserHistoryDictionary.cs.body")
    }
    private lateinit var activity: ComponentActivity

    @BeforeTest fun setUp() {
        history.parentFile!!.mkdirs()
        history.writeText("learned")
        context.prefs().edit { putBoolean(EncryptedBackupSetting.KEY_ENABLED, true) }
    }

    @AfterTest fun tearDown() {
        history.parentFile!!.deleteRecursively()
        file.delete()
        context.prefs().edit { clear() }
    }

    @Test fun `the row is on the Advanced screen`() {
        Robolectric.setupService(LatinIME::class.java) // which the other settings need
        show { AdvancedSettingsScreen { } }
        assertTrue(shows(R.string.tactus_encrypted_backup_title), "${texts()}")
    }

    @Test fun `a backup is written under the password that was typed twice`() {
        file.writeText("an older and longer file ".repeat(1000)) // which must leave no tail behind
        showPreference()
        write("correct horse", "correct horse")
        waitFor(R.string.tactus_encrypted_backup_written)
        val zip = ByteArrayOutputStream()
        file.inputStream().use { EncryptedBackup.decrypt("correct horse".toCharArray(), it, zip) }
        assertTrue(zip.size() > 0)
    }

    @Test fun `two different passwords write nothing`() {
        file.writeText("as it was")
        showPreference()
        write("correct horse", "correct house")
        waitFor(R.string.tactus_encrypted_backup_password_mismatch)
        assertEquals("as it was", file.readText())
    }

    @Test fun `cancelling the second password ends it`() {
        file.writeText("as it was")
        showPreference()
        tap(R.string.tactus_encrypted_backup_export)
        type("correct horse")
        tap(android.R.string.ok)
        assertTrue(shows(R.string.tactus_encrypted_backup_password_again), "${texts()}")
        tap(android.R.string.cancel)
        assertEquals(emptyList(), fields())
        assertEquals("as it was", file.readText())
    }

    @Test fun `what is typed is not readable on the screen`() {
        showPreference()
        tap(R.string.tactus_encrypted_backup_export)
        assertTrue(SemanticsProperties.Password in fields().single().config)
    }

    @Test fun `a wrong password restores nothing and the right one does`() {
        file.outputStream().use {
            LearnedWordsWriter.write(context.filesDir, emptyList(), "correct horse".toCharArray(), it, iterations = 1000)
        }
        val backup = file.readBytes()
        history.writeText("newer")
        showPreference()

        restore("wrong horse")
        waitFor(R.string.tactus_encrypted_backup_wrong_password)
        assertEquals("newer", history.readText())
        tap(android.R.string.ok)

        restore("correct horse")
        // it is not there for a moment, while the restored one takes its place
        waitUntil { runCatching { history.readText() }.getOrNull() == "learned" }
        val restored = context.resources.getQuantityString(R.plurals.tactus_encrypted_backup_restored, 0, 0)
        waitUntil { restored in texts() }
        assertTrue(!shows(R.string.tactus_encrypted_backup_working), "${texts()}")
        assertContentEquals(backup, file.readBytes())
    }

    private fun write(first: String, second: String) {
        tap(R.string.tactus_encrypted_backup_export)
        type(first)
        tap(android.R.string.ok)
        type(second)
        tap(android.R.string.ok)
    }

    private fun restore(password: String) {
        tap(R.string.tactus_encrypted_backup_restore)
        type(password)
        tap(android.R.string.ok)
    }

    private fun showPreference() = show {
        EncryptedBackupPreference(Setting(context, EncryptedBackupSetting.KEY_ENABLED, R.string.tactus_encrypted_backup_title) { })
    }

    private fun show(content: @Composable () -> Unit) {
        activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        SettingsActivity.settingsContainer = SettingsContainer(activity)
        val picksTheFile = object : ActivityResultRegistryOwner {
            override val activityResultRegistry = object : ActivityResultRegistry() {
                override fun <I, O> onLaunch(requestCode: Int, contract: ActivityResultContract<I, O>, input: I, options: ActivityOptionsCompat?) {
                    @Suppress("UNCHECKED_CAST") dispatchResult(requestCode, Uri.fromFile(file) as O)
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

    private fun tap(id: Int) {
        val text = context.getString(id)
        val node = nodes().lastOrNull { text in it.texts() && SemanticsActions.OnClick in it.config }
            ?: error("no \"$text\" to tap in ${texts()}")
        assertTrue(SemanticsProperties.Disabled !in node.config, "\"$text\" is disabled")
        node.config[SemanticsActions.OnClick].action!!()
        idle()
    }

    private fun type(text: String) {
        val field = fields().singleOrNull() ?: error("no single field to type into in ${texts()}")
        field.config[SemanticsActions.SetText].action!!(AnnotatedString(text))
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
    private fun fields() = nodes().filter { SemanticsActions.SetText in it.config }
    private fun SemanticsNode.texts() = config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }

    /** Everything on the screen, dialogs last. Each dialog is a window of its own. */
    private fun nodes(): List<SemanticsNode> {
        val windows = listOf(activity.window) + ShadowDialog.getShownDialogs().filter { it.isShowing }.mapNotNull { it.window }
        return windows.mapNotNull { composeRoot(it.decorView) }
            .flatMap { it.semanticsOwner.getAllSemanticsNodes(mergingEnabled = true) }
    }

    private fun composeRoot(view: View): RootForTest? = view as? RootForTest
        ?: (view as? ViewGroup)?.children?.firstNotNullOfOrNull { composeRoot(it) }
}
