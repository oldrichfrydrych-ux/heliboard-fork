// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.backup

import android.app.job.JobParameters
import android.app.job.JobService
import android.provider.DocumentsContract
import android.util.Log
import helium314.keyboard.compat.isUserLocked
import java.util.Date

/**
 * Writes one automatic backup, off every thread that matters.
 *
 * ### Why it checks the lock itself
 *
 * The preferences are device-protected and readable before the first unlock; the files —
 * dictionaries, custom fonts, the background image — are under `filesDir` and are not. So a backup
 * written then would **not fail**. It would succeed, be silently missing half of what it should
 * hold, and push a complete one out of the five that are kept. Rescheduling is the only safe answer,
 * and `JobScheduler` has no "wait for unlock" constraint to express it with.
 */
class BackupJobService : JobService() {

    override fun onStartJob(params: JobParameters?): Boolean {
        if (isUserLocked(this)) {
            // Not an error and not recorded as one: nothing is wrong, the files are simply not
            // readable yet. Asking again is cheaper than explaining it in the settings screen.
            AutoBackup.schedule(this)
            return false
        }
        Thread({
            try {
                writeOne()
            } catch (t: Throwable) {
                AutoBackup.recordError(this, t.message ?: t.javaClass.simpleName)
                Log.w(TAG, "automatic backup failed", t)
            } finally {
                jobFinished(params, false)
            }
        }, "tactus-auto-backup").start()
        return true
    }

    /** Nothing is resumable, and the thread cleans up after itself if the write fails. Only a
     *  process killed in the middle of it leaves an unfinished zip behind. */
    override fun onStopJob(params: JobParameters?) = false

    private fun writeOne() {
        val tree = AutoBackup.folder(this) ?: return
        val resolver = contentResolver
        val target = BackupFolder.createZip(resolver, tree, BackupFolder.nameFor(Date()))
            ?: throw IllegalStateException("the backup folder is not available")

        BackupFolder.fill(
            open = { resolver.openOutputStream(target) },
            discard = { DocumentsContract.deleteDocument(resolver, target) },
        ) { BackupWriter.writeConfiguration(this, it) }

        AutoBackup.recordSuccess(this, System.currentTimeMillis())
        prune(tree)
    }

    /** Deletes our oldest beyond [AutoBackup.KEEP]. Never anything else in the folder. */
    private fun prune(tree: android.net.Uri) {
        val children = BackupFolder.children(contentResolver, tree)
        val doomed = BackupFolder.namesToDelete(children.map { it.second }, AutoBackup.KEEP).toSet()
        for ((id, name) in children) {
            if (name in doomed) runCatching { BackupFolder.delete(contentResolver, tree, id) }
                .onFailure { Log.w(TAG, "could not delete $name", it) }
        }
    }

    companion object {
        private const val TAG = "AutoBackup"
    }
}
