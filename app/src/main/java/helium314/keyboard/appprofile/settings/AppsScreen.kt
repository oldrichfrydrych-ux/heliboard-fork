// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.appprofile.settings

import android.content.Context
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
import androidx.compose.runtime.collectAsState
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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import helium314.keyboard.appprofile.AppProfile
import helium314.keyboard.appprofile.AppProfileSummary
import helium314.keyboard.latin.R
import helium314.keyboard.latin.utils.NextScreenIcon
import helium314.keyboard.settings.SearchSettingsScreen
import helium314.keyboard.settings.SettingsActivity
import helium314.keyboard.settings.SettingsDestination
import helium314.keyboard.settings.preferences.Preference
import helium314.keyboard.settings.preferences.PreferenceGroup
import helium314.keyboard.latin.utils.getActivity
import helium314.keyboard.theming.settings.knownThemeNames
import helium314.keyboard.latin.utils.AppsUtils
import helium314.keyboard.latin.utils.dpToPx
import helium314.keyboard.latin.utils.prefs
import helium314.keyboard.settings.dialogs.ThreeButtonAlertDialog
import helium314.keyboard.suggestionoverride.SuggestionOverride
import helium314.keyboard.theming.perapp.AppThemes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The apps the keyboard behaves differently in, and in a line what differs. A tap opens the page for
 * one app, [AppProfileScreen].
 *
 * The app list comes from [AppsUtils.getPackagesWithNameAndIcon], which only sees launcher
 * activities, so no new manifest permission is involved, and the app last typed in is offered first.
 * A configured app that is no longer installed keeps its row under its package name: there is no
 * label to show, and dropping the entry would hide a setting.
 */
@Composable
fun AppsScreen(onClickBack: () -> Unit) {
    val ctx = LocalContext.current
    val prefs = ctx.prefs()
    prefChanges()
    val installed = rememberInstalledApps()
    var adding by rememberSaveable { mutableStateOf(false) }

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
    }

    // Sorted by what the rows show, which is the label and only without one the package.
    val apps = AppProfile.configuredApps(prefs).entries
        .map { (packageName, summary) -> Triple(packageName, installed?.find { it.first == packageName }, summary) }
        .sortedBy { (packageName, app, _) -> (app?.second ?: packageName).lowercase() }

    SearchSettingsScreen(
        onClickBack = onClickBack,
        title = stringResource(R.string.theming_per_app),
        settings = emptyList(),
        content = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    stringResource(if (apps.isEmpty()) R.string.theming_per_app_empty else R.string.theming_per_app_note),
                    Modifier.padding(horizontal = 28.dp, vertical = 8.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium,
                )
                if (apps.isNotEmpty()) PreferenceGroup {
                    apps.forEach { (packageName, app, summary) ->
                        val missing = if (installed != null && app == null)
                            stringResource(R.string.theming_per_app_not_installed) + ". " else ""
                        Preference(
                            name = app?.second ?: packageName,
                            description = missing + summary.describe(ctx),
                            leading = { AppIcon(app?.third) },
                            onClick = { SettingsDestination.navigateTo(SettingsDestination.AppProfile + packageName) },
                        ) { NextScreenIcon() }
                    }
                }
                TextButton({ adding = true }, Modifier.padding(horizontal = 16.dp)) {
                    Text(stringResource(R.string.theming_per_app_add))
                }
            }
        },
    )

    if (adding) {
        AddAppDialog(
            packageInfos = installed.orEmpty(),
            // The keyboard is itself a launcher app, so it appears in this list; an entry for it
            // would never apply, because AppThemes.rememberApp clears the current app for its own
            // package on purpose. Excluded the same way an app that already has a row is.
            already = apps.map { it.first }.toSet() + ctx.packageName,
            onDismissRequest = { adding = false },
        ) { packageName ->
            adding = false
            SettingsDestination.navigateTo(SettingsDestination.AppProfile + packageName)
        }
    }
}

/** What differs, in a few words, in the order the app's page shows it. */
internal fun AppProfileSummary.describe(context: Context): String =
    parts(context).joinToString(", ").replaceFirstChar { it.uppercase() }

internal fun AppProfileSummary.parts(context: Context): List<String> = listOfNotNull(
    if (theme) context.getString(R.string.app_profile_summary_theme) else null,
    heightPercent?.let { context.getString(R.string.app_profile_summary_height, percent(it)) },
    if (ownPinnedKeys) context.getString(R.string.app_profile_summary_pinned_keys) else null,
    folder?.let { context.getString(R.string.app_profile_summary_folder, it) },
    if (forcedSuggestions) context.getString(R.string.app_profile_summary_suggestions) else null,
)

internal fun percent(value: Int) = "$value %"

/** Package, label and icon of every app with a launcher icon, or null until they are read. */
@Composable
internal fun rememberInstalledApps(): List<Triple<String, String, Drawable?>>? {
    val ctx = LocalContext.current
    var apps by remember { mutableStateOf<List<Triple<String, String, Drawable?>>?>(null) }
    LaunchedEffect(Unit) {
        apps = withContext(Dispatchers.IO) { AppsUtils.getPackagesWithNameAndIcon(ctx.packageManager) }
    }
    return apps
}

/**
 * Read this to be drawn again whenever any preference changes.
 *
 * It returns a value on purpose: a composable returning nothing is redrawn on its own, without its
 * caller. And a row whose arguments did not change is skipped when its screen is redrawn, so each row
 * that reads a preference reads this too.
 */
@Composable
internal fun prefChanges(): Int =
    (LocalContext.current.getActivity() as? SettingsActivity)?.prefChanged?.collectAsState()?.value ?: 0

@Composable
internal fun AppIcon(icon: Drawable?) {
    Box(Modifier.size(32.dp)) {
        if (icon != null) {
            val px = 32.dpToPx(LocalResources.current)
            Image(icon.toBitmap(px, px).asImageBitmap(), null)
        }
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
                            AppIcon(icon)
                            Text(name, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
            }
        },
    )
}
