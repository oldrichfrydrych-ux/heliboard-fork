// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.settings.dialogs

import android.graphics.drawable.Drawable
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import helium314.keyboard.latin.R
import helium314.keyboard.latin.utils.AppsUtils
import helium314.keyboard.latin.utils.dpToPx
import helium314.keyboard.latin.utils.prefs
import helium314.keyboard.settings.Setting
import helium314.keyboard.settings.preferences.Preference
import helium314.keyboard.suggestionoverride.SuggestionOverride
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Picks the apps whose fields get suggestions even though they ask for none.
 *
 * Built on the same parts as the gesture-data included-apps dialog in
 * `settings/screens/gesturedata/BackgroundGatheringSettings.kt`: the app list comes from
 * [AppsUtils.getPackagesWithNameAndIcon], which only sees launcher activities, so no new manifest
 * permission is involved. Two things differ from that one, both on purpose: this is an inclusion
 * list with no include-by-default switch, and it offers the app last typed in near the top, since
 * the person reaching this screen has usually just come from the app they want.
 *
 * The selection is written on dismiss, so the dialog is also how it is cleared: deselecting
 * everything stores an empty list.
 */
@Composable
fun ForcedSuggestionAppsDialog(onDismissRequest: () -> Unit) {
    val ctx = LocalContext.current
    var packageInfos by remember { mutableStateOf(emptyList<Triple<String, String, Drawable?>>()) }
    var selected by remember { mutableStateOf(SuggestionOverride.forcedApps(ctx.prefs()).toSet()) }
    var filter by remember { mutableStateOf(TextFieldValue()) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        if (packageInfos.isEmpty())
            scope.launch(Dispatchers.IO) { packageInfos = AppsUtils.getPackagesWithNameAndIcon(ctx.packageManager) }
    }

    // The order is computed from the selection as it was when the list arrived, not as it is now:
    // re-sorting on every tap would move the row out from under the finger that just hit it.
    val lastApp = remember { SuggestionOverride.lastApp }
    val sorted = remember(packageInfos) {
        val selectedWhenListed = selected
        packageInfos.sortedWith(
            compareBy(
                { it.first !in selectedWhenListed },
                { it.first != lastApp },
                { it.second.lowercase() },
            )
        )
    }

    ThreeButtonAlertDialog(
        onDismissRequest = {
            SuggestionOverride.setForcedApps(ctx, selected)
            onDismissRequest()
        },
        onConfirmed = { },
        confirmButtonText = null,
        cancelButtonText = stringResource(R.string.dialog_close),
        title = { Text(stringResource(R.string.prefs_suggestion_override_apps)) },
        content = { Column {
            TextField(
                value = filter,
                onValueChange = { filter = it },
                singleLine = true,
                label = { Text(stringResource(R.string.label_search_key)) },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search)
            )
            Spacer(Modifier.height(6.dp))
            LazyColumn {
                val filtered = sorted.filter {
                    // A lowercase query matches the package name too; a query with capitals is
                    // taken as being about the label, as the gesture-data dialog has it.
                    if (filter.text.lowercase() == filter.text)
                        filter.text in it.first || filter.text in it.second.lowercase()
                    else
                        filter.text in it.second
                }
                items(filtered, { it.first }) { (packageName, name, icon) ->
                    val isSelected = packageName in selected
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable {
                                selected = if (isSelected) selected - packageName else selected + packageName
                            }
                            .padding(vertical = 5.dp),
                        Arrangement.spacedBy(6.dp),
                        Alignment.CenterVertically
                    ) {
                        Box(Modifier.size(32.dp)) {
                            if (icon != null) {
                                val px = 32.dpToPx(LocalResources.current)
                                Image(icon.toBitmap(px, px).asImageBitmap(), name)
                            }
                        }
                        Column(Modifier.weight(1f)) {
                            CompositionLocalProvider(LocalTextStyle provides MaterialTheme.typography.bodyLarge) {
                                Text(name)
                            }
                            CompositionLocalProvider(LocalTextStyle provides MaterialTheme.typography.bodyMedium) {
                                Text(packageName)
                            }
                        }
                        if (isSelected)
                            Icon(
                                painterResource(R.drawable.ic_setup_check),
                                stringResource(R.string.prefs_suggestion_override_apps),
                                Modifier.size(32.dp),
                                MaterialTheme.colorScheme.primary
                            )
                    }
                }
            }
        } }
    )
}

/**
 * The settings row that opens [ForcedSuggestionAppsDialog] and shows how many apps are on the list.
 *
 * It lives here rather than inside the `Setting(...)` entry in upstream's `TextCorrectionScreen.kt`
 * so that file keeps a one-line body and the next `git merge upstream/main` has less to conflict
 * with — the fork's rule about shared files, see CLAUDE.md.
 */
@Composable
fun ForcedSuggestionAppsPreference(setting: Setting) {
    val ctx = LocalContext.current
    var showDialog by rememberSaveable { mutableStateOf(false) }
    // Read during composition, so closing the dialog refreshes the count.
    val chosen = SuggestionOverride.forcedApps(ctx.prefs()).size
    Preference(
        name = setting.title,
        description = if (chosen == 0) setting.description
            else pluralStringResource(R.plurals.prefs_suggestion_override_apps_count, chosen, chosen),
        onClick = { showDialog = true },
    )
    if (showDialog)
        ForcedSuggestionAppsDialog { showDialog = false }
}
