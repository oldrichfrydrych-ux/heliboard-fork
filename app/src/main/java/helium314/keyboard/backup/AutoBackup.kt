// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.backup

import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.ComponentName
import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import androidx.core.content.edit
import androidx.core.net.toUri
import helium314.keyboard.latin.App
import helium314.keyboard.latin.utils.prefs

/**
 * When a backup is wanted, and where it goes.
 *
 * Changing a snippet, a theme or a setting asks for one; the asking is all that happens on the
 * keyboard's thread. A [BackupJobService] writes it, at least [DELAY_MS] later.
 *
 * ### Why a job and not something simpler
 *
 * The IME process is killed often and without warning, so a coroutine holding a `delay` would just
 * not run — which is the single failure this feature exists to prevent. A foreground service, the
 * pattern the swipe index uses, would put a notification on screen for a zip of a few hundred
 * kilobytes. `JobScheduler` is in the framework, so it costs no dependency, and `setMinimumLatency`
 * needs API 24, which is `minSdk`.
 *
 * Not `setPersisted`: that requires `RECEIVE_BOOT_COMPLETED`, and this app adds no permission. A
 * backup lost to a reboot is written at the next change instead.
 */
object AutoBackup {

    const val JOB_ID = 0x7AC705
    private const val DELAY_MS = 30_000L

    /** How many of ours the folder keeps. The assignment says five. */
    const val KEEP = 5

    /** Also the settings entry's key, so the screen needs no SettingsWithoutKey addition upstream. */
    const val KEY_FOLDER = AUTO_BACKUP_PREFIX + "folder_uri"
    private const val KEY_LAST_SUCCESS = AUTO_BACKUP_PREFIX + "last_success"
    private const val KEY_LAST_ERROR = AUTO_BACKUP_PREFIX + "last_error"


    /**
     * The listener, held by this object on purpose.
     *
     * `SharedPreferences` keeps only a weak reference to its listeners, so one created at a call
     * site and forgotten stops firing at the next garbage collection -- and the symptom is a feature
     * that works for a few minutes after every start and then quietly does not. Holding it in an
     * `object` is the fix and the reason it is written this way rather than inline.
     *
     * It asks [App] for the context rather than holding one. Keeping even an application context in
     * a static field is what `StaticFieldLeak` complains about, and while an application context is
     * not actually a leak, there is no need to argue with the check when `App.getApp()` is right
     * there.
     */
    private val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        App.getApp()?.let { onPreferenceChanged(it, key) }
    }

    /** Starts watching for changes worth a backup. Called once, from `App.onCreate`. */
    fun watch(context: Context) {
        runCatching {
            context.applicationContext.prefs().registerOnSharedPreferenceChangeListener(listener)
        }
    }

    fun folder(context: Context): Uri? =
        context.prefs().getString(KEY_FOLDER, null)?.let { runCatching { it.toUri() }.getOrNull() }

    fun setFolder(context: Context, uri: Uri?) {
        context.prefs().edit {
            if (uri == null) remove(KEY_FOLDER) else putString(KEY_FOLDER, uri.toString())
            remove(KEY_LAST_ERROR)
        }
    }

    /** Milliseconds, or 0 when none has succeeded yet. */
    fun lastSuccess(context: Context): Long = context.prefs().getLong(KEY_LAST_SUCCESS, 0L)

    /** What went wrong last time, or null. Cleared by the next success. */
    fun lastError(context: Context): String? = context.prefs().getString(KEY_LAST_ERROR, null)

    fun recordSuccess(context: Context, at: Long) =
        context.prefs().edit { putLong(KEY_LAST_SUCCESS, at); remove(KEY_LAST_ERROR) }

    fun recordError(context: Context, message: String) =
        context.prefs().edit { putString(KEY_LAST_ERROR, message) }

    /**
     * A preference changed. Decides whether that is worth a backup — and does nothing else, because
     * this runs on whichever thread made the change, and that is routinely the one drawing the
     * keyboard.
     */
    fun onPreferenceChanged(context: Context, key: String?) {
        if (key == null || !BackupKeys.isConfiguration(key)) return
        if (folder(context) == null) return
        schedule(context)
    }

    /**
     * Asks for a backup in [DELAY_MS].
     *
     * Scheduling the same id again **replaces** the pending job rather than queueing another, so a
     * burst of edits — renaming five snippets in a row — leaves one backup rather than five. That
     * is the "s odstupem" the assignment asks for, and it is a property of `JobScheduler` rather
     * than something this has to implement.
     */
    fun schedule(context: Context) {
        val scheduler = context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler ?: return
        val job = JobInfo.Builder(JOB_ID, ComponentName(context, BackupJobService::class.java))
            .setMinimumLatency(DELAY_MS)
            .setRequiresDeviceIdle(false)
            .setRequiresCharging(false)
            .build()
        runCatching { scheduler.schedule(job) }
    }
}
