// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.settings.sections

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import helium314.keyboard.latin.R
import helium314.keyboard.settings.SearchSettingsScreen
import helium314.keyboard.settings.SettingsActivity
import helium314.keyboard.settings.SettingsDestination
import helium314.keyboard.settings.preferences.PreferenceCategory
import helium314.keyboard.settings.preferences.PreferenceGroup
import helium314.keyboard.swipe.GestureAvailability

/**
 * The settings home screen: a keyboard, then ten sections in four named groups.
 *
 * It replaces a screen that listed thirteen rows in one undivided block, with a comment explaining
 * that grouping them would have meant deciding a taxonomy. Four groups and ten rows is that
 * taxonomy; the argument for it is in the design doc, and the rows themselves are
 * [SettingsSections.all], so the screen is a rendering of data rather than a hand-written list.
 *
 * Three of the old thirteen rows are gone from here because they now sit inside the screen they
 * belong to, and two pairs that shared an icon no longer exist as pairs.
 */
@Composable
fun SectionsHomeScreen(
    onClickBack: () -> Unit,
) {
    SearchSettingsScreen(
        onClickBack = onClickBack,
        title = stringResource(R.string.tactus_settings_title),
        settings = emptyList(),
    ) {
        Scaffold(contentWindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom)) { innerPadding ->
            Column(Modifier.verticalScroll(rememberScrollState()).padding(innerPadding)) {
                KeyboardPreviewCard()
                SettingsGroup.entries.forEach { group ->
                    val sections = SettingsSections.all.filter { it.group == group && it.isAvailable() }
                    if (sections.isEmpty()) return@forEach
                    PreferenceCategory(stringResource(group.titleRes))
                    PreferenceGroup {
                        sections.forEach { section ->
                            SettingsActivity.settingsContainer[section.settingKey]?.Preference()
                        }
                    }
                }
            }
        }
    }
}

/**
 * Whether this section is worth a row on this device.
 *
 * Only gesture typing can be missing: its decoder is a native library that a build may not carry,
 * and upstream already hides its settings on that basis. Everything else is always there.
 */
private fun SettingsSection.isAvailable(): Boolean =
    route != SettingsDestination.GestureTyping || GestureAvailability.gestureDecodingAvailable()
