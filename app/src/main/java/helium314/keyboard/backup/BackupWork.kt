// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.backup

import android.content.Context
import android.content.res.Resources
import android.net.Uri
import android.provider.DocumentsContract
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import helium314.keyboard.latin.R
import helium314.keyboard.latin.utils.Log
import helium314.keyboard.settings.dialogs.InfoDialog
import helium314.keyboard.settings.preferences.writeBackup
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * A backup being written or read back, and what the screen says about it.
 *
 * The main thread used to wait for it, so the screen stood still for as long as it took, and a
 * finished backup was not mentioned at all: it looked the same as one that was never made.
 */
class BackupWork internal constructor(
    private val scope: CoroutineScope,
    private val resources: Resources,
    outcome: MutableState<String?>,
) {
    internal var isUnderWay by mutableStateOf(false)
        private set
    internal var outcome by outcome

    /**
     * Runs [work] off the main thread, and then [afterwards] on it, whether it worked or not.
     *
     * Not cut short when the screen goes away: a restore without what comes after it leaves the
     * keyboard with files that are no longer there.
     */
    fun start(@StringRes done: Int, @StringRes failed: Int, afterwards: () -> Unit = { }, work: () -> Unit) {
        isUnderWay = true
        scope.launch {
            val result = withContext(NonCancellable) {
                withContext(Dispatchers.IO) { runCatching(work) }.also { afterwards() }
            }
            isUnderWay = false
            outcome = result.fold(
                onSuccess = { resources.getString(done) },
                onFailure = {
                    Log.w("BackupWork", "a backup could not be written or restored", it)
                    resources.getString(failed, it.message ?: it.javaClass.simpleName)
                },
            )
        }
    }
}

/** Shows its own dialogs, while there is work and once it is done. */
@Composable
fun rememberBackupWork(): BackupWork {
    val scope = rememberCoroutineScope()
    val resources = LocalResources.current
    val outcome = rememberSaveable { mutableStateOf<String?>(null) }
    val work = remember { BackupWork(scope, resources, outcome) }
    if (work.isUnderWay)
        // Cannot be sent away: nothing in the settings may change under a restore.
        Dialog(onDismissRequest = { }) {
            Surface(shape = MaterialTheme.shapes.medium) {
                Text(stringResource(R.string.tactus_encrypted_backup_working), Modifier.padding(24.dp))
            }
        }
    work.outcome?.let { InfoDialog(it) { work.outcome = null } }
    return work
}

/** Writes the manual backup into the file the user picked. A file that did not get all of it goes. */
fun writeManualBackup(ctx: Context, uri: Uri) {
    var isBegun = false
    BackupFolder.fill(
        // "wt" truncates. Written over a longer file, "w" can leave the tail of that one
        open = { ctx.contentResolver.openOutputStream(uri, "wt")?.also { isBegun = true } },
        discard = {
            // one that was never opened may be an older backup, picked to be written over
            if (isBegun) DocumentsContract.deleteDocument(ctx.contentResolver, uri) else deleteIfEmpty(ctx, uri)
        },
    ) { writeBackup(ctx, it) }
}
