// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.settings.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import helium314.keyboard.expander.Snippet
import helium314.keyboard.expander.SnippetStore
import helium314.keyboard.latin.R
import helium314.keyboard.latin.utils.Theme
import helium314.keyboard.settings.SearchScreen
import helium314.keyboard.settings.dialogs.ThreeButtonAlertDialog
import helium314.keyboard.settings.initPreview
import helium314.keyboard.latin.utils.previewDark

@Composable
fun ExpanderScreen(
    onClickBack: () -> Unit,
) {
    val ctx = LocalContext.current
    // bump to force re-reading snippets from storage after an add/edit/delete or enable toggle
    var refreshKey by remember { mutableIntStateOf(0) }
    val snippets = remember(refreshKey) { SnippetStore.getAll(ctx) }
    var enabled by remember(refreshKey) { mutableStateOf(SnippetStore.isEnabled(ctx)) }
    var selected: Snippet? by remember { mutableStateOf(null) }
    var showAdd by remember { mutableStateOf(false) }

    fun refresh() { refreshKey++ }

    SearchScreen(
        onClickBack = onClickBack,
        title = { Text(stringResource(R.string.settings_screen_expander)) },
        menu = listOf(
            stringResource(
                if (enabled) R.string.expander_menu_disable else R.string.expander_menu_enable
            ) to {
                SnippetStore.setEnabled(ctx, !enabled)
                refresh()
            }
        ),
        filteredItems = { term ->
            snippets.filter { it.trigger.contains(term, true) || it.expansion.contains(term, true) }
        },
        itemContent = { snippet ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { selected = snippet }
                    .padding(vertical = 6.dp, horizontal = 16.dp)
            ) {
                Column {
                    Text(snippet.trigger, style = MaterialTheme.typography.bodyLarge)
                    Text(
                        snippet.expansion,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1
                    )
                }
                Icon(painterResource(R.drawable.ic_edit), stringResource(R.string.expander_edit_snippet))
            }
        }
    )
    if (selected != null) {
        EditSnippetDialog(selected!!, onDismiss = { selected = null; refresh() })
    }
    if (showAdd) {
        EditSnippetDialog(Snippet("", ""), isNew = true, onDismiss = { showAdd = false; refresh() })
    }
    ExtendedFloatingActionButton(
        onClick = { showAdd = true },
        text = { Text(stringResource(R.string.expander_add_snippet)) },
        icon = { Icon(painterResource(R.drawable.ic_edit), stringResource(R.string.expander_add_snippet)) },
        modifier = Modifier.wrapContentSize(Alignment.BottomEnd).padding(all = 12.dp)
            .then(Modifier.safeDrawingPadding())
    )
}

@Composable
private fun EditSnippetDialog(snippet: Snippet, isNew: Boolean = false, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    var trigger by remember { mutableStateOf(snippet.trigger) }
    var expansion by remember { mutableStateOf(snippet.expansion) }

    fun save() {
        SnippetStore.upsert(ctx, original = if (isNew) null else snippet, Snippet(trigger.trim(), expansion))
    }

    ThreeButtonAlertDialog(
        onDismissRequest = onDismiss,
        onConfirmed = { save() },
        checkOk = { trigger.isNotBlank() && expansion.isNotBlank() },
        confirmButtonText = stringResource(R.string.save),
        neutralButtonText = if (isNew) null else stringResource(R.string.delete),
        onNeutral = { SnippetStore.delete(ctx, snippet); onDismiss() },
        title = { Text(stringResource(if (isNew) R.string.expander_add_snippet else R.string.expander_edit_snippet)) },
        content = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                TextField(
                    value = trigger,
                    onValueChange = { trigger = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text(stringResource(R.string.expander_trigger_hint)) },
                )
                TextField(
                    value = expansion,
                    onValueChange = { expansion = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.expander_expansion_hint)) },
                    keyboardActions = KeyboardActions { if (trigger.isNotBlank() && expansion.isNotBlank()) { save(); onDismiss() } }
                )
                Text(
                    stringResource(R.string.expander_placeholder_help),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    )
}

@Preview
@Composable
private fun Preview() {
    initPreview(LocalContext.current)
    Theme(previewDark) {
        Surface {
            ExpanderScreen {}
        }
    }
}
