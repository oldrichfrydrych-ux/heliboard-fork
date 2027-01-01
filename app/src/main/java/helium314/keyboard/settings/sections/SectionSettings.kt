// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.settings.sections

import android.content.Context
import android.os.Build
import androidx.compose.material3.MaterialTheme
import helium314.keyboard.latin.R
import helium314.keyboard.latin.utils.NextScreenIcon
import helium314.keyboard.latin.utils.SubtypeLocaleUtils.displayName
import helium314.keyboard.latin.utils.SubtypeSettings
import helium314.keyboard.settings.Setting
import helium314.keyboard.settings.SettingsDestination
import helium314.keyboard.settings.SettingsWithoutKey
import helium314.keyboard.settings.preferences.AppLanguagePreference
import helium314.keyboard.settings.preferences.AppLanguageSetting
import helium314.keyboard.settings.preferences.Preference
import helium314.keyboard.voice.settings.createVoiceInputSetting

/**
 * The rows that open another screen.
 *
 * Three of these used to be rows on the home screen, next to twelve others. They are rows inside
 * the screen they belong to now -- a layout is a property of a language, dictionaries are where
 * suggestions come from, a theme belongs with the rest of the appearance -- which is what removes
 * the three pairs of home rows that covered the same ground.
 *
 * They are registered `Setting`s rather than plain composables for one reason: `SettingsContainer`
 * is what the search box looks through, and a row that is not in it cannot be found by typing its
 * name. That is exactly how per-app themes became unfindable.
 */
fun createReparentedSettings(context: Context) = listOfNotNull(
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU)
        Setting(context, AppLanguageSetting.KEY, R.string.tactus_app_language) { AppLanguagePreference() }
    else null,
    Setting(
        context, SettingsWithoutKey.SCREEN_LAYOUTS,
        R.string.settings_screen_secondary_layouts,
    ) {
        Preference(
            name = it.title,
            onClick = { SettingsDestination.navigateTo(SettingsDestination.Layouts) },
        ) { NextScreenIcon() }
    },
    Setting(
        context, SettingsWithoutKey.SCREEN_DICTIONARIES,
        R.string.dictionary_settings_category,
    ) {
        Preference(
            name = it.title,
            onClick = { SettingsDestination.navigateTo(SettingsDestination.Dictionaries) },
        ) { NextScreenIcon() }
    },
    Setting(
        context, SettingsWithoutKey.SCREEN_THEMING,
        R.string.settings_screen_theming,
    ) {
        Preference(
            name = it.title,
            onClick = { SettingsDestination.navigateTo(SettingsDestination.Theming) },
        ) { NextScreenIcon() }
    },
    Setting(
        context, SettingsWithoutKey.APP_THEMES,
        R.string.theming_per_app, R.string.theming_per_app_note,
    ) {
        Preference(
            name = it.title,
            description = it.description,
            onClick = { SettingsDestination.navigateTo(SettingsDestination.AppThemes) },
        ) { NextScreenIcon() }
    },
    // Registered only while the row is worth showing, so that after the gathering window closes
    // searching "gesture data" does not offer a way into a programme that has ended.
    if (!showGestureDataRow()) null else Setting(
        context, SettingsWithoutKey.SCREEN_GESTURE_DATA,
        R.string.gesture_data_screen,
    ) {
        Preference(
            name = it.title,
            onClick = { SettingsDestination.navigateTo(SettingsDestination.DataGathering) },
        ) { NextScreenIcon() }
    },
)

/**
 * The ten sections, as rows.
 *
 * Registered in `SettingsContainer` so that typing "clipboard" offers the clipboard screen and not
 * only the five settings on it, and built from [SettingsSections.all] so the home screen and the
 * search box can never disagree about what the sections are.
 *
 * Each row carries its section's icon in the leading slot, tinted with its group's accent -- the
 * one place the four groups become visible on a row rather than only in a heading.
 */
fun createSectionSettings(context: Context) = SettingsSections.all.map { section ->
    Setting(context, section.settingKey, section.titleRes) {
        val accent = accentFor(section, MaterialTheme.colorScheme)
        Preference(
            name = it.title,
            // Read here rather than taken from Setting.description, which is a @StringRes fixed
            // when the container is built: the enabled languages change while the app is open.
            description = if (section.route == SettingsDestination.Languages)
                enabledLanguagesLabel(SubtypeSettings.getEnabledSubtypes(true).map { s -> s.displayName() })
            else null,
            onClick = { SettingsDestination.navigateTo(section.route) },
            leading = { SectionIcon(section.iconRes, accent) },
            // No trailing chevron, deliberately. Every one of the ten rows opens a screen, so a
            // chevron on each marks nothing. The rows above, inside the sections, keep theirs:
            // there they sit beside rows that open a dialog where they stand, and the chevron is
            // what tells the two apart.
        )
    }
} + createVoiceInputSetting(context)

/**
 * The two theming rows on the appearance screen, in order.
 *
 * A list rather than two keys written into `AppearanceScreen.kt` so that "per-app themes is
 * reachable by browsing, not only by search" is a unit test. That it was registered and rendered
 * nowhere is the shape the original defect had, one level up.
 */
fun appearanceThemeItems(): List<Any?> = listOf(
    SettingsWithoutKey.SCREEN_THEMING,
    SettingsWithoutKey.APP_THEMES,
)
