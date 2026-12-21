// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.settings.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import helium314.keyboard.latin.R
import helium314.keyboard.latin.settings.Defaults
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.Log
import helium314.keyboard.latin.utils.getActivity
import helium314.keyboard.latin.utils.prefs
import helium314.keyboard.settings.SearchSettingsScreen
import helium314.keyboard.settings.SettingsActivity

/**
 * The clipboard history: whether it is kept, for how long, and where.
 *
 * One third of upstream's "Preferences", lifted out whole -- it was already its own category there
 * (`settings_category_clipboard_history`), which is the clearest sign that it was never the same
 * topic as the twenty-two settings above it.
 */
fun clipboardItems(
    historyEnabled: Boolean,
    useFiles: Boolean,
): List<Any?> = listOf(
    Settings.PREF_ENABLE_CLIPBOARD_HISTORY,
    if (historyEnabled) Settings.PREF_CLIPBOARD_HISTORY_RETENTION_TIME else null,
    if (historyEnabled) Settings.PREF_CLIPBOARD_HISTORY_PINNED_FIRST else null,
    if (historyEnabled) Settings.PREF_CLIPBOARD_USE_FILES else null,
    if (historyEnabled && useFiles) Settings.PREF_CLIPBOARD_FILES_SIZE_LIMIT else null,
)

@Composable
fun ClipboardScreen(
    onClickBack: () -> Unit,
) {
    val prefs = LocalContext.current.prefs()
    val b = (LocalContext.current.getActivity() as? SettingsActivity)?.prefChanged?.collectAsState()
    if ((b?.value ?: 0) < 0)
        Log.v("irrelevant", "stupid way to trigger recomposition on preference change")
    SearchSettingsScreen(
        onClickBack = onClickBack,
        title = stringResource(R.string.settings_section_clipboard),
        settings = clipboardItems(
            historyEnabled = prefs.getBoolean(
                Settings.PREF_ENABLE_CLIPBOARD_HISTORY, Defaults.PREF_ENABLE_CLIPBOARD_HISTORY
            ),
            useFiles = prefs.getBoolean(
                Settings.PREF_CLIPBOARD_USE_FILES, Defaults.PREF_CLIPBOARD_USE_FILES
            ),
        ),
    )
}
