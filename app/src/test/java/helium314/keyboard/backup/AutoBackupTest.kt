// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.backup

import android.app.job.JobScheduler
import android.content.Context
import android.net.Uri
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import helium314.keyboard.latin.App
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.prefs
import org.junit.Before
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * What asks for a backup, and what does not.
 *
 * The second test is the one worth having. `recent_emojis` is written every time an emoji is tapped,
 * so a listener that treated it as a settings change would reschedule the job continuously while
 * the keyboard was in use — and because each reschedule restarts the minimum latency, the backup
 * would be pushed back for as long as someone kept typing. The feature would write least exactly
 * when there was most to write.
 */
@RunWith(RobolectricTestRunner::class)
class AutoBackupTest {

    private val context: Context get() = ApplicationProvider.getApplicationContext()

    private val scheduler get() =
        context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as JobScheduler

    private fun pendingBackups() = scheduler.allPendingJobs.count { it.id == AutoBackup.JOB_ID }

    @Before fun clear() {
        scheduler.cancelAll()
        context.prefs().edit().clear().commit()
    }

    @Test fun aChangedSettingAsksForABackup() {
        AutoBackup.setFolder(context, Uri.parse("content://tree/test"))

        AutoBackup.onPreferenceChanged(context, "theme_colors")

        assertEquals(1, pendingBackups(), "a changed setting should have asked for a backup")
    }

    /**
     * The same, through the listener rather than around it.
     *
     * `App.getApp()` used to hand the application out once and answer null ever after. Loading the
     * keyboard makes `JniUtils` the one that takes it, so by the time a setting changed there was
     * no context left and the feature did nothing at all -- which the tests here could not see,
     * because they called `onPreferenceChanged` themselves.
     */
    @Test fun aSettingChangedAfterTheKeyboardLoadedAsksForABackup() {
        AutoBackup.setFolder(context, Uri.parse("content://tree/test"))
        AutoBackup.watch(context)
        App.getApp() // what JniUtils does when the keyboard loads

        context.prefs().edit().putString("theme_colors", "dark").commit()
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(1, pendingBackups(), "a setting changed in the preferences did not ask for a backup")
    }

    @Test fun tappingAnEmojiDoesNot() {
        AutoBackup.setFolder(context, Uri.parse("content://tree/test"))

        AutoBackup.onPreferenceChanged(context, Settings.PREF_RECENT_EMOJIS)

        assertEquals(0, pendingBackups(), "a record of which emoji were used asked for a backup")
    }

    /** Its own bookkeeping would otherwise be a backup every thirty seconds, for ever. */
    @Test fun recordingASuccessDoesNotAskForAnother() {
        AutoBackup.setFolder(context, Uri.parse("content://tree/test"))

        AutoBackup.onPreferenceChanged(context, AUTO_BACKUP_PREFIX + "last_success")

        assertEquals(0, pendingBackups(), "the feature asked itself for another backup")
    }

    @Test fun nothingIsAskedForWhileNoFolderIsChosen() {
        AutoBackup.onPreferenceChanged(context, "theme_colors")

        assertEquals(0, pendingBackups(), "asked for a backup with nowhere to put it")
    }

    /** A burst of edits is one backup, not one each: scheduling the same id replaces. */
    @Test fun aBurstOfChangesAsksOnce() {
        AutoBackup.setFolder(context, Uri.parse("content://tree/test"))

        repeat(5) { AutoBackup.onPreferenceChanged(context, "theme_colors") }

        assertEquals(1, pendingBackups(), "a burst of edits left more than one backup pending")
    }

    @Test fun theFolderAndTheLastErrorSurviveARead() {
        assertEquals(null, AutoBackup.folder(context))
        AutoBackup.setFolder(context, Uri.parse("content://tree/test"))
        assertEquals("content://tree/test", AutoBackup.folder(context).toString())

        AutoBackup.recordError(context, "no such folder")
        assertEquals("no such folder", AutoBackup.lastError(context))

        AutoBackup.recordSuccess(context, 1_700_000_000_000)
        assertEquals(1_700_000_000_000, AutoBackup.lastSuccess(context))
        assertEquals(null, AutoBackup.lastError(context), "a success should clear the last error")
    }
}
