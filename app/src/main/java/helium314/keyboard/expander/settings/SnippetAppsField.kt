// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.expander.settings

import android.graphics.drawable.Drawable
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import helium314.keyboard.latin.R
import helium314.keyboard.latin.utils.AppsUtils
import helium314.keyboard.latin.utils.dpToPx
import helium314.keyboard.settings.dialogs.ThreeButtonAlertDialog
import helium314.keyboard.suggestionoverride.SuggestionOverride
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The snippet editor's row for [helium314.keyboard.expander.Snippet.apps]: what is chosen now, and
 * a tap to change it.
 *
 * The apps come from [AppsUtils.getPackagesWithNameAndIcon], which sees launcher activities only,
 * so no new manifest permission is involved.
 */
@Composable
fun SnippetAppsField(apps: Set<String>, onChange: (Set<String>) -> Unit) {
    val ctx = LocalContext.current
    var installed by remember { mutableStateOf(emptyList<Triple<String, String, Drawable?>>()) }
    var choosing by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        installed = withContext(Dispatchers.IO) { AppsUtils.getPackagesWithNameAndIcon(ctx.packageManager) }
    }
    val names = remember(installed) { installed.associate { it.first to it.second } }

    Column(Modifier.fillMaxWidth().clickable(role = Role.Button) { choosing = true }.padding(vertical = 8.dp)) {
        Text(stringResource(R.string.expander_apps), style = MaterialTheme.typography.bodyMedium)
        Text(
            if (apps.isEmpty()) stringResource(R.string.expander_apps_everywhere)
            // An app that is gone has no name left, so it is shown by its package.
            else apps.map { names[it] ?: it }.sortedBy { it.lowercase() }.joinToString(", "),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.primary,
        )
    }
    if (choosing) {
        SnippetAppsDialog(installed, apps, onChange) { choosing = false }
    }
}

/** The checklist. Each tick applies at once; the snippet itself is saved by the editor. */
@Composable
private fun SnippetAppsDialog(
    installed: List<Triple<String, String, Drawable?>>,
    apps: Set<String>,
    onChange: (Set<String>) -> Unit,
    onDismissRequest: () -> Unit,
) {
    var filter by rememberSaveable { mutableStateOf("") }
    // Ordered by the choice as it was when the list arrived: re-sorting on every tick would move
    // the row out from under the finger that has just hit it.
    val rows = remember(installed) {
        val known = installed.mapTo(HashSet()) { it.first }
        // An app that was uninstalled still has to be offered, or it could never be unticked.
        val gone = apps.filterNot { it in known }.map { Triple(it, it, null) }
        val lastApp = SuggestionOverride.lastApp
        (installed + gone).sortedWith(
            compareBy({ it.first !in apps }, { it.first != lastApp }, { it.second.lowercase() })
        )
    }
    ThreeButtonAlertDialog(
        onDismissRequest = onDismissRequest,
        onConfirmed = { },
        confirmButtonText = null,
        cancelButtonText = stringResource(R.string.dialog_close),
        title = { Text(stringResource(R.string.expander_apps)) },
        content = {
            Column {
                TextField(
                    value = filter,
                    onValueChange = { filter = it },
                    singleLine = true,
                    label = { Text(stringResource(R.string.label_search_key)) },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                )
                Spacer(Modifier.height(6.dp))
                LazyColumn {
                    items(rows.filter { it.second.contains(filter, true) }, { it.first }) { (app, name, icon) ->
                        val chosen = app in apps
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .toggleable(chosen, role = Role.Checkbox) {
                                    onChange(if (it) apps + app else apps - app)
                                }
                                .padding(vertical = 5.dp),
                            Arrangement.spacedBy(6.dp),
                            Alignment.CenterVertically,
                        ) {
                            Box(Modifier.size(32.dp)) {
                                if (icon != null) {
                                    val px = 32.dpToPx(LocalResources.current)
                                    Image(icon.toBitmap(px, px).asImageBitmap(), null)
                                }
                            }
                            Text(name, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                            Checkbox(checked = chosen, onCheckedChange = null)
                        }
                    }
                }
            }
        },
    )
}
