// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.theming.settings

import android.graphics.drawable.Drawable
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import helium314.keyboard.keyboard.KeyboardSwitcher
import helium314.keyboard.latin.R
import helium314.keyboard.settings.SearchSettingsScreen
import helium314.keyboard.latin.utils.AppsUtils
import helium314.keyboard.latin.utils.dpToPx
import helium314.keyboard.latin.utils.prefs
import helium314.keyboard.settings.dialogs.ThreeButtonAlertDialog
import helium314.keyboard.suggestionoverride.SuggestionOverride
import helium314.keyboard.theming.perapp.AppThemes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * The apps that have a theme of their own, and what each of them uses.
 *
 * Built on the same parts as [helium314.keyboard.settings.dialogs.ForcedSuggestionAppsDialog]: the
 * app list comes from [AppsUtils.getPackagesWithNameAndIcon], which only sees launcher activities,
 * so no new manifest permission is involved, and the app last typed in is offered first. Two things
 * differ. This one lists only the apps already configured, adding one through a second list, because
 * each entry carries a *pair* of choices rather than a checkbox. And it prints no package name while
 * choosing -- the one exception being a configured app that is no longer installed, where there is
 * no label or icon to show and dropping the entry would throw away a setting.
 *
 * Each change is written immediately, so closing is not a save and there is nothing to cancel.
 */
@Composable
fun AppThemesScreen(onClickBack: () -> Unit) {
    val ctx = LocalContext.current
    val prefs = ctx.prefs()
    var packageInfos by remember { mutableStateOf(emptyList<Triple<String, String, Drawable?>>()) }
    var refreshKey by remember { mutableIntStateOf(0) }
    var adding by rememberSaveable { mutableStateOf(false) }
    // package to slot; null while no theme is being picked
    var editing by rememberSaveable { mutableStateOf<Pair<String, Boolean>?>(null) }
    // An app that has only just been picked has no preference key yet, so configuredApps cannot
    // know about it. It is held here until one of its halves is set. Without this, backing out of
    // the theme picker -- or choosing None in it, which removes a key that was never written --
    // drops the app the user just added without a word, and a night-only pair is unreachable.
    var pending by rememberSaveable { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        if (packageInfos.isEmpty())
            scope.launch(Dispatchers.IO) { packageInfos = AppsUtils.getPackagesWithNameAndIcon(ctx.packageManager) }
    }

    // A half naming a theme that has since been deleted is cleared once, on open. The keyboard's
    // own read path does not check this -- it would mean prefs.all on the build path -- so the
    // check lives here, where the whole preference map is being read anyway.
    LaunchedEffect(Unit) {
        val known = knownThemeNames(prefs)
        AppThemes.configuredApps(prefs).forEach { (packageName, pair) ->
            if (pair.first != null && pair.first !in known)
                AppThemes.setThemeFor(ctx, packageName, night = false, themeName = null)
            if (pair.second != null && pair.second !in known)
                AppThemes.setThemeFor(ctx, packageName, night = true, themeName = null)
        }
        refreshKey++
    }

    val entries = remember(refreshKey) { AppThemes.configuredApps(prefs) }
    val labels = remember(packageInfos) { packageInfos.associate { it.first to it.second } }
    val icons = remember(packageInfos) { packageInfos.associate { it.first to it.third } }

    // configuredApps is keyed by package, which is deliberately not what the rows show, so the
    // order has to come from the label instead; an app with no label left (uninstalled) sorts by
    // the package, which is also what its row prints.
    val rows = remember(entries, pending, labels) {
        val extra = pending?.takeIf { it !in entries }?.let { mapOf(it to (null to null)) }.orEmpty()
        (entries + extra).entries.sortedBy { (labels[it.key] ?: it.key).lowercase() }
    }

    fun write(packageName: String, night: Boolean, themeName: String?) {
        AppThemes.setThemeFor(ctx, packageName, night, themeName)
        // Clearing a half of the app just added takes the placeholder row with it, so an app whose
        // halves are both cleared disappears whether or not it was added in this sitting.
        if (themeName == null && packageName == pending) pending = null
        KeyboardSwitcher.getInstance().setThemeNeedsReload()
        refreshKey++
    }

    SearchSettingsScreen(
        onClickBack = onClickBack,
        title = stringResource(R.string.theming_per_app),
        settings = emptyList(),
        content = {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
                Text(
                    stringResource(R.string.theming_per_app_note),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                )
                Spacer(Modifier.height(6.dp))
                if (rows.isEmpty()) {
                    Text(stringResource(R.string.theming_per_app_empty), Modifier.padding(vertical = 6.dp))
                } else {
                    rows.forEach { (packageName, pair) ->
                        AppRow(
                            label = labels[packageName] ?: packageName,
                            installed = packageName in labels,
                            icon = icons[packageName],
                            day = pair.first,
                            night = pair.second,
                            onEditDay = { editing = packageName to false },
                            onEditNight = { editing = packageName to true },
                        )
                    }
                }
                TextButton({ adding = true }) { Text(stringResource(R.string.theming_per_app_add)) }
            }
        },
    )


    if (adding) {
        AddAppDialog(
            packageInfos = packageInfos,
            // The keyboard is itself a launcher app, so it appears in this list; an entry for it
            // would never apply, because AppThemes.rememberApp clears the current app for its own
            // package on purpose. Excluded the same way an app that already has a row is.
            already = rows.map { it.key }.toSet() + ctx.packageName,
            onDismissRequest = { adding = false },
        ) { packageName ->
            adding = false
            pending = packageName
            editing = packageName to false
        }
    }

    val slot = editing
    if (slot != null) {
        val (packageName, night) = slot
        AppThemePickerDialog(
            title = stringResource(
                if (night) R.string.theming_per_app_night else R.string.theming_per_app_day
            ),
            night = night,
            selected = AppThemes.themeFor(prefs, packageName, night),
            onDismissRequest = { editing = null },
        ) { themeName ->
            write(packageName, night, themeName)
            editing = null
        }
    }
}

/** One configured app: its icon and name, and the two halves of its pair, each tappable. */
@Composable
private fun AppRow(
    label: String,
    installed: Boolean,
    icon: Drawable?,
    day: String?,
    night: String?,
    onEditDay: () -> Unit,
    onEditNight: () -> Unit,
) {
    val none = stringResource(R.string.theming_per_app_none)
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(32.dp)) {
                if (icon != null) {
                    val px = 32.dpToPx(LocalResources.current)
                    Image(icon.toBitmap(px, px).asImageBitmap(), label)
                }
            }
            Column(Modifier.weight(1f)) {
                Text(label, style = MaterialTheme.typography.bodyLarge)
                if (!installed) {
                    Text(
                        stringResource(R.string.theming_per_app_not_installed),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(start = 38.dp)) {
            Half(stringResource(R.string.theming_per_app_day), day ?: none, Modifier.weight(1f), onEditDay)
            Half(stringResource(R.string.theming_per_app_night), night ?: none, Modifier.weight(1f), onEditNight)
        }
    }
}

@Composable
private fun Half(slot: String, themeName: String, modifier: Modifier, onClick: () -> Unit) {
    Column(modifier.clickable(onClick = onClick).padding(vertical = 6.dp, horizontal = 2.dp)) {
        Text(slot, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        Text(themeName, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodyMedium)
    }
}

/**
 * Picks an app to add. Every launcher app, filtered by name, with the app last typed in first --
 * [SuggestionOverride.lastApp], which already holds exactly that and, unlike
 * [AppThemes.current], is not cleared when the settings take the focus.
 */
@Composable
private fun AddAppDialog(
    packageInfos: List<Triple<String, String, Drawable?>>,
    already: Set<String>,
    onDismissRequest: () -> Unit,
    onPicked: (String) -> Unit,
) {
    var filter by remember { mutableStateOf(TextFieldValue()) }
    val lastApp = remember { SuggestionOverride.lastApp }
    // Computed once from the list, not from `already` as it changes, so nothing moves under a
    // finger that has just landed on it -- the reason ForcedSuggestionAppsDialog gives for the same.
    val sorted = remember(packageInfos) {
        packageInfos.sortedWith(compareBy({ it.first != lastApp }, { it.second.lowercase() }))
    }

    ThreeButtonAlertDialog(
        onDismissRequest = onDismissRequest,
        onConfirmed = { },
        confirmButtonText = null,
        cancelButtonText = stringResource(R.string.dialog_close),
        title = { Text(stringResource(R.string.theming_per_app_add)) },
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
                    val filtered = sorted.filter {
                        it.first !in already && filter.text.lowercase() in it.second.lowercase()
                    }
                    items(filtered, { it.first }) { (packageName, name, icon) ->
                        Row(
                            Modifier.fillMaxWidth().clickable { onPicked(packageName) }.padding(vertical = 5.dp),
                            Arrangement.spacedBy(6.dp),
                            Alignment.CenterVertically,
                        ) {
                            Box(Modifier.size(32.dp)) {
                                if (icon != null) {
                                    val px = 32.dpToPx(LocalResources.current)
                                    Image(icon.toBitmap(px, px).asImageBitmap(), name)
                                }
                            }
                            Text(name, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
            }
        },
    )
}
