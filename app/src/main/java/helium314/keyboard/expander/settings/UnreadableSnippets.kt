// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.expander.settings

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import helium314.keyboard.expander.SnippetStore
import helium314.keyboard.latin.R
import helium314.keyboard.latin.utils.IntentUtils
import helium314.keyboard.settings.dialogs.ConfirmationDialog
import helium314.keyboard.settings.filePicker

/**
 * Said at the top of the list when the stored snippets cannot be read, with the two things that can
 * be done about it: take the text out, and begin with an empty list.
 *
 * Without them the screen was a dead end. Nothing could be added, the import was hidden, and the
 * copy the warning speaks of was somewhere no user can reach.
 */
@Composable
fun UnreadableSnippets(onReport: (String) -> Unit, onStartedAgain: () -> Unit) {
    val ctx = LocalContext.current
    val res = LocalResources.current
    var asking by rememberSaveable { mutableStateOf(false) }
    val savePicker = filePicker { uri ->
        val failed = runCatching {
            ctx.contentResolver.openOutputStream(uri, "wt")?.use { out ->
                out.write(SnippetStore.unreadableText(ctx).orEmpty().toByteArray())
            } ?: error("no output stream for the chosen file")
        }.isFailure
        if (failed) onReport(res.getString(R.string.expander_export_failed))
    }
    Column {
        Text(
            stringResource(R.string.expander_unreadable_warning),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.error,
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = {
                savePicker.launch(
                    IntentUtils.getResolvableTypeIntent(ctx, "text/plain")
                        .setAction(Intent.ACTION_CREATE_DOCUMENT)
                        .putExtra(Intent.EXTRA_TITLE, "tactus-snippets-unreadable.txt")
                )
            }) { Text(stringResource(R.string.tactus_snippets_save_unreadable)) }
            TextButton(onClick = { asking = true }) { Text(stringResource(R.string.tactus_snippets_start_again)) }
        }
    }
    if (asking) {
        ConfirmationDialog(
            onDismissRequest = { asking = false },
            onConfirmed = {
                SnippetStore.startAgain(ctx)
                onStartedAgain()
            },
            title = { Text(stringResource(R.string.tactus_snippets_start_again_question)) },
            content = { Text(stringResource(R.string.tactus_snippets_start_again_message)) },
            confirmButtonText = stringResource(R.string.tactus_snippets_start_again),
        )
    }
}
