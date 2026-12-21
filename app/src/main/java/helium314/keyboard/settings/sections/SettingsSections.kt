// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.settings.sections

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import helium314.keyboard.latin.R
import helium314.keyboard.settings.SettingsDestination

/**
 * The four groups the settings home screen is divided into, in display order.
 *
 * Upstream drew thirteen rows in one undivided container, with a comment saying the grouping was
 * left out because it would mean deciding a taxonomy nobody had asked for. This is that taxonomy,
 * asked for: what a row is *about*, so a reader can skip three quarters of the screen.
 */
enum class SettingsGroup {
    /** Languages, what gets suggested, and how a word is entered. */
    TYPING,

    /** What the keyboard looks like and which keys it shows. */
    LOOK,

    /** What it does back: haptics, sound, clipboard, snippets. */
    BEHAVIOUR,

    /** Everything that is not about typing at all. */
    SYSTEM,
}

/**
 * One row of the settings home screen.
 *
 * The home screen is built from a list of these rather than from hand-written rows, which is what
 * makes two of the design's acceptance criteria testable instead of checked by eye: that no icon
 * is used twice (it regressed twice while the rows were written by hand) and that every row leads
 * to a route the navigation host actually registers.
 */
data class SettingsSection(
    val route: String,
    @StringRes val titleRes: Int,
    @DrawableRes val iconRes: Int,
    val group: SettingsGroup,
)

object SettingsSections {

    /**
     * The ten sections, in display order, grouped as [SettingsGroup] lists them.
     *
     * Five titles are reused from upstream because the name did not change; the other five are the
     * fork's own, because the row now covers something different from what upstream's screen did
     * -- "Suggestions and correction" also holds the dictionaries, "Keys and toolbar" also holds
     * the popup and hint settings that used to sit under "Preferences", and "Touch and sound" and
     * "Clipboard" are two thirds of that screen split out.
     */
    val all: List<SettingsSection> = listOf(
        SettingsSection(
            SettingsDestination.Languages,
            R.string.language_and_layouts_title,
            R.drawable.ic_section_languages,
            SettingsGroup.TYPING,
        ),
        SettingsSection(
            SettingsDestination.TextCorrection,
            R.string.settings_section_suggestions,
            R.drawable.ic_section_suggestions,
            SettingsGroup.TYPING,
        ),
        SettingsSection(
            SettingsDestination.GestureTyping,
            R.string.settings_screen_gesture,
            R.drawable.ic_section_glide,
            SettingsGroup.TYPING,
        ),
        SettingsSection(
            SettingsDestination.Appearance,
            R.string.settings_section_theme,
            R.drawable.ic_section_theme,
            SettingsGroup.LOOK,
        ),
        SettingsSection(
            SettingsDestination.Toolbar,
            R.string.settings_section_keys,
            R.drawable.ic_section_keys,
            SettingsGroup.LOOK,
        ),
        SettingsSection(
            SettingsDestination.Feedback,
            R.string.settings_section_feedback,
            R.drawable.ic_section_feedback,
            SettingsGroup.BEHAVIOUR,
        ),
        SettingsSection(
            SettingsDestination.Clipboard,
            R.string.settings_section_clipboard,
            R.drawable.ic_section_clipboard,
            SettingsGroup.BEHAVIOUR,
        ),
        SettingsSection(
            SettingsDestination.Expander,
            R.string.settings_screen_expander,
            R.drawable.ic_section_expander,
            SettingsGroup.BEHAVIOUR,
        ),
        SettingsSection(
            SettingsDestination.Advanced,
            R.string.settings_screen_advanced,
            R.drawable.ic_section_advanced,
            SettingsGroup.SYSTEM,
        ),
        SettingsSection(
            SettingsDestination.About,
            R.string.settings_screen_about,
            R.drawable.ic_section_about,
            SettingsGroup.SYSTEM,
        ),
    )
}
