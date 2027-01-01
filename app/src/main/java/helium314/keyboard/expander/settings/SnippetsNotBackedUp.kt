// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.expander.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import helium314.keyboard.backup.AutoBackup
import helium314.keyboard.backup.backupFolderPicker
import helium314.keyboard.latin.R

/**
 * Says that no automatic backup is made, or that the last one failed, with the way to put it right.
 * Nothing while it works.
 *
 * It is off until a folder is chosen, and that was only said in the middle of the Advanced screen,
 * where nobody goes who does not already know. The snippets are what is lost without it.
 */
@Composable
fun SnippetsNotBackedUp() {
    val ctx = LocalContext.current
    var folder by remember { mutableStateOf(AutoBackup.folder(ctx)) }
    var error by remember { mutableStateOf(AutoBackup.lastError(ctx)) }
    val picker = backupFolderPicker { folder = it; error = null }
    if (folder != null && error == null) return
    Column {
        Text(
            error?.takeIf { folder != null }?.let { stringResource(R.string.auto_backup_failed, it) }
                ?: stringResource(R.string.tactus_snippets_no_backup),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.error,
        )
        TextButton(onClick = { picker.launch(folder) }) {
            Text(stringResource(R.string.tactus_backup_choose_folder))
        }
    }
}
