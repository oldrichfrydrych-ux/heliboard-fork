// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.appprofile.settings

import helium314.keyboard.settings.preferences.switchRow
import helium314.keyboard.settings.preferences.saidByRow
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import helium314.keyboard.appprofile.AppProfile
import helium314.keyboard.appprofile.AppProfileSummary
import helium314.keyboard.expander.SnippetApps
import helium314.keyboard.expander.SnippetStore
import helium314.keyboard.expander.panel.SnippetPanel
import helium314.keyboard.keyboard.KeyboardSwitcher
import helium314.keyboard.latin.R
import helium314.keyboard.latin.common.Constants.Separators
import helium314.keyboard.latin.common.LocaleUtils.localizedDisplayName
import helium314.keyboard.latin.settings.Defaults
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.settings.SettingsSubtype.Companion.toSettingsSubtype
import helium314.keyboard.latin.utils.GestureDataGatheringSettings.filterBackgroundGatheringToolbarKeys
import helium314.keyboard.latin.utils.ToolbarMode
import helium314.keyboard.latin.utils.prefs
import helium314.keyboard.latin.utils.NextScreenIcon
import helium314.keyboard.settings.SearchSettingsScreen
import helium314.keyboard.settings.Setting
import helium314.keyboard.settings.SettingsDestination
import helium314.keyboard.settings.dialogs.ConfirmationDialog
import helium314.keyboard.settings.dialogs.ListPickerDialog
import helium314.keyboard.settings.preferences.Preference
import helium314.keyboard.settings.preferences.PreferenceCategory
import helium314.keyboard.settings.preferences.PreferenceGroup
import helium314.keyboard.settings.preferences.ReorderSwitchPreference
import helium314.keyboard.settings.preferences.SliderPreference
import helium314.keyboard.suggestionoverride.SuggestionOverride
import helium314.keyboard.theming.perapp.AppThemes
import helium314.keyboard.theming.settings.AppThemePickerDialog

/**
 * Everything the keyboard does differently in one app, each value changeable and each able to go
 * back to "as elsewhere". Every change is written at once, so there is nothing to save or cancel.
 */
@Composable
fun AppProfileScreen(packageName: String, onClickBack: () -> Unit) {
    val ctx = LocalContext.current
    val prefs = ctx.prefs()
    prefChanges()
    val app = rememberInstalledApps()?.find { it.first == packageName }
    val profile = AppProfile.configuredApps(prefs)[packageName] ?: AppProfileSummary()

    SearchSettingsScreen(
        onClickBack = onClickBack,
        title = app?.second ?: packageName,
        settings = emptyList(),
        content = {
            Column(Modifier.verticalScroll(rememberScrollState()).windowInsetsPadding(WindowInsets.navigationBars)) {
                // The list shows only apps that differ, so without this line an app just added and
                // left alone would seem to have been lost.
                if (profile == AppProfileSummary()) Text(
                    stringResource(R.string.app_profile_nothing),
                    Modifier.padding(horizontal = 28.dp, vertical = 8.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium,
                )
                PreferenceCategory(stringResource(R.string.settings_group_look))
                PreferenceGroup {
                    ThemeRow(packageName, night = false)
                    ThemeRow(packageName, night = true)
                    HeightRow(packageName)
                }
                PreferenceCategory(stringResource(R.string.app_profile_tools))
                PreferenceGroup {
                    PinnedKeysRow(packageName)
                    FolderRow(packageName)
                    SnippetsHereRow(packageName)
                }
                PreferenceCategory(stringResource(R.string.settings_group_typing))
                PreferenceGroup {
                    ForceSuggestionsRow(packageName)
                    LanguageRow(packageName)
                }
                if (profile != AppProfileSummary()) RemoveButton(packageName, profile, onClickBack)
            }
        },
    )
}

@Composable
private fun ThemeRow(packageName: String, night: Boolean) {
    prefChanges()
    val ctx = LocalContext.current
    var picking by rememberSaveable { mutableStateOf(false) }
    val title = stringResource(if (night) R.string.app_profile_theme_night else R.string.app_profile_theme_day)
    val theme = AppThemes.themeFor(ctx.prefs(), packageName, night)
    Preference(
        name = title,
        description = theme ?: stringResource(R.string.theming_per_app_none),
        onClick = { picking = true },
    )
    if (picking) AppThemePickerDialog(title, night, theme, onDismissRequest = { picking = false }) {
        AppThemes.setThemeFor(ctx, packageName, night, it)
        KeyboardSwitcher.getInstance().setThemeNeedsReload()
    }
}

@Composable
private fun HeightRow(packageName: String) {
    val asElsewhere = stringResource(R.string.theming_per_app_none)
    SliderPreference(
        name = stringResource(R.string.app_profile_height),
        key = AppProfile.PREF_HEIGHT_PREFIX + packageName,
        default = AppProfile.USUAL_HEIGHT_PERCENT,
        range = AppProfile.MIN_HEIGHT_PERCENT.toFloat()..AppProfile.MAX_HEIGHT_PERCENT.toFloat(),
        stepSize = AppProfile.HEIGHT_STEP,
        description = { AppProfile.validHeight(it)?.let(::percent) ?: asElsewhere },
    )
}

/**
 * The same dialog as for the usual pinned keys, on this app's own preference. Its default is the
 * usual list, so an own list starts as a copy, and its Default button removes the preference.
 */
@Composable
private fun PinnedKeysRow(packageName: String) {
    prefChanges()
    val ctx = LocalContext.current
    val prefs = ctx.prefs()
    val key = AppProfile.PREF_PINNED_PREFIX + packageName
    val usual = prefs.getString(Settings.PREF_PINNED_TOOLBAR_KEYS, Defaults.PREF_PINNED_TOOLBAR_KEYS)!!
        .filterBackgroundGatheringToolbarKeys(prefs)
    val state = prefs.getString(key, null)?.let { own ->
        val count = own.split(Separators.ENTRY).count { it.endsWith(Separators.KV + true) }
        stringResource(R.string.app_profile_pinned_keys_own, count)
    } ?: stringResource(R.string.theming_per_app_none)
    val shown = Settings.readToolbarMode(prefs).let { it == ToolbarMode.EXPANDABLE || it == ToolbarMode.SUGGESTION_STRIP }
    val hint = if (shown) "" else "\n" + stringResource(R.string.app_profile_pinned_keys_hidden)
    ReorderSwitchPreference(
        Setting(ctx, key, R.string.app_profile_pinned_keys) { },
        default = usual,
        description = state + hint,
    )
}

@Composable
private fun FolderRow(packageName: String) {
    prefChanges()
    val ctx = LocalContext.current
    val prefs = ctx.prefs()
    var picking by rememberSaveable { mutableStateOf(false) }
    val title = stringResource(R.string.app_profile_folder)
    val asElsewhere = stringResource(R.string.theming_per_app_none)
    val folder = AppProfile.folder(prefs, packageName)
    Preference(name = title, description = folder ?: asElsewhere, onClick = { picking = true })
    if (picking) {
        val folders = SnippetPanel.folders(SnippetApps.usable(SnippetStore.getAll(ctx), packageName))
        ListPickerDialog(
            onDismissRequest = { picking = false },
            // the chosen one stays on offer even if its last snippet is gone
            items = listOf("") + (folders + listOfNotNull(folder)).distinct(),
            selectedItem = folder ?: "",
            title = { Text(title) },
            getItemName = { it.ifEmpty { asElsewhere } },
            onItemSelected = {
                val key = AppProfile.PREF_FOLDER_PREFIX + packageName
                prefs.edit { if (it.isEmpty()) remove(key) else putString(key, it) }
            },
        )
    }
}

@Composable
private fun SnippetsHereRow(packageName: String) {
    val count = SnippetStore.getAll(LocalContext.current).count { packageName in it.apps }
    if (count == 0) return
    Preference(
        name = stringResource(R.string.app_profile_snippets_here),
        description = "$count",
        onClick = { SettingsDestination.navigateTo(SettingsDestination.Expander) },
    ) { NextScreenIcon() }
}

/** The same list as the dialog in Text correction, seen from one app. */
@Composable
private fun ForceSuggestionsRow(packageName: String) {
    prefChanges()
    val ctx = LocalContext.current
    val apps = SuggestionOverride.forcedApps(ctx.prefs())
    val forced = packageName in apps
    fun set(on: Boolean) = SuggestionOverride.setForcedApps(ctx, if (on) apps + packageName else apps - packageName)
    Preference(
        name = stringResource(R.string.app_profile_force_suggestions),
        description = stringResource(R.string.app_profile_force_suggestions_summary),
        onClick = { set(!forced) },
        modifier = Modifier.switchRow(forced),
    ) { Switch(checked = forced, onCheckedChange = { set(it) }, modifier = Modifier.saidByRow()) }
}

/** The keyboard records this itself, so it can only be forgotten here, not chosen. */
@Composable
private fun LanguageRow(packageName: String) {
    prefChanges()
    val prefs = LocalContext.current.prefs()
    val key = Settings.PREF_SAVED_APP_SUBTYPE_PREFIX + packageName
    val language = prefs.getString(key, null)
        ?.toSettingsSubtype()?.locale?.localizedDisplayName(LocalResources.current)
    val on = prefs.getBoolean(Settings.PREF_SAVE_SUBTYPE_PER_APP, Defaults.PREF_SAVE_SUBTYPE_PER_APP)
    val openLanguages = { SettingsDestination.navigateTo(SettingsDestination.Languages) }
    Preference(
        name = stringResource(R.string.app_profile_language),
        description = when {
            !on -> stringResource(R.string.app_profile_language_off)
            language == null -> stringResource(R.string.app_profile_language_none)
            else -> language
        },
        onClick = openLanguages,
    ) {
        if (on && language != null)
            TextButton({ prefs.edit { remove(key) } }) { Text(stringResource(R.string.app_profile_language_forget)) }
        else NextScreenIcon()
    }
}

@Composable
private fun RemoveButton(packageName: String, profile: AppProfileSummary, onRemoved: () -> Unit) {
    val ctx = LocalContext.current
    var asking by rememberSaveable { mutableStateOf(false) }
    Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), Arrangement.Start, Alignment.CenterVertically) {
        TextButton({ asking = true }) {
            Text(stringResource(R.string.app_profile_remove), color = MaterialTheme.colorScheme.error)
        }
    }
    if (asking) {
        val language = if (ctx.prefs().contains(Settings.PREF_SAVED_APP_SUBTYPE_PREFIX + packageName)) stringResource(R.string.app_profile_summary_language) else null
        val lost = (profile.parts(ctx) + listOfNotNull(language)).joinToString(", ")
        ConfirmationDialog(
            onDismissRequest = { asking = false },
            onConfirmed = {
                AppProfile.remove(ctx.prefs(), packageName)
                KeyboardSwitcher.getInstance().setThemeNeedsReload()
                onRemoved()
            },
            title = { Text(stringResource(R.string.app_profile_remove)) },
            content = { Text(stringResource(R.string.app_profile_remove_message, lost)) },
            confirmButtonText = stringResource(R.string.app_profile_remove_confirm),
        )
    }
}
