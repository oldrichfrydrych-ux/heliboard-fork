// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.backup

import android.content.Intent
import android.net.Uri
import android.text.format.DateUtils
import androidx.activity.compose.ManagedActivityResultLauncher
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import helium314.keyboard.latin.R
import helium314.keyboard.settings.Setting
import helium314.keyboard.settings.preferences.Preference

/**
 * The automatic backup's one settings entry: pick a folder, see when it last worked.
 *
 * Fork-owned, so `AdvancedScreen` needs one line and an import rather than a block.
 */
@Composable
fun AutoBackupPreference(setting: Setting) {
    val ctx = LocalContext.current
    var folder by remember { mutableStateOf(AutoBackup.folder(ctx)) }
    var lastSuccess by remember { mutableLongStateOf(AutoBackup.lastSuccess(ctx)) }
    val error = AutoBackup.lastError(ctx)

    val picker = backupFolderPicker {
        folder = it
        lastSuccess = AutoBackup.lastSuccess(ctx)
    }

    val summary = when {
        folder == null -> stringResource(R.string.auto_backup_off)
        error != null -> stringResource(R.string.auto_backup_failed, error)
        lastSuccess == 0L -> stringResource(R.string.auto_backup_waiting)
        else -> stringResource(
            R.string.auto_backup_last,
            DateUtils.getRelativeTimeSpanString(lastSuccess, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS),
        )
    }

    Preference(
        name = setting.title,
        description = summary + "\n" + stringResource(R.string.auto_backup_contents),
        onClick = { picker.launch(folder) },
    )
}

/** Asks for the folder and starts backing up into it. */
@Composable
fun backupFolderPicker(onPicked: (Uri) -> Unit): ManagedActivityResultLauncher<Uri?, Uri?> {
    val ctx = LocalContext.current
    return rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        // Without this the grant dies with the activity, and the job would find the folder gone at
        // the first backup after a restart -- which is exactly the failure nobody would notice.
        runCatching {
            ctx.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
        }
        AutoBackup.setFolder(ctx, uri)
        // Now rather than at the next change, or what is there today waits for a day it is edited.
        AutoBackup.schedule(ctx)
        onPicked(uri)
    }
}
