// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.settings.sections

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import helium314.keyboard.latin.R
import helium314.keyboard.latin.utils.JniUtils
import helium314.keyboard.settings.SettingsDestination
import helium314.keyboard.settings.screens.gesturedata.END_DATE_EPOCH_MILLIS
import helium314.keyboard.settings.screens.gesturedata.TWO_WEEKS_IN_MILLIS

/**
 * The four groups the settings home screen is divided into, in display order.
 *
 * Upstream drew thirteen rows in one undivided container, with a comment saying the grouping was
 * left out because it would mean deciding a taxonomy nobody had asked for. This is that taxonomy,
 * asked for: what a row is *about*, so a reader can skip three quarters of the screen.
 */
enum class SettingsGroup(@StringRes val titleRes: Int) {
    /** Languages, what gets suggested, and how a word is entered. */
    TYPING(R.string.settings_group_typing),

    /** What the keyboard looks like and which keys it shows. */
    LOOK(R.string.settings_group_look),

    /** What it does back: haptics, sound, clipboard, snippets. */
    BEHAVIOUR(R.string.settings_group_behaviour),

    /** Everything that is not about typing at all. */
    SYSTEM(R.string.settings_group_system),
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
    /**
     * How far round the colour wheel this section's accent sits from the theme's primary, in
     * degrees.
     *
     * Written out per section rather than computed from the position in [SettingsSections.all],
     * because a colour computed from a position is a colour that changes when the list is
     * reordered: inserting one section would repaint every section below it, and a section moved
     * to another group would hand its colour to whatever took its place. The shift belongs to the
     * section, so it travels with it.
     *
     * The ten are 36 degrees apart in display order, which has a second effect worth keeping: the
     * sections of one group land on neighbouring hues, so a group still reads as a colour family
     * while its rows are told apart.
     */
    val hueShift: Float,
) {
    /**
     * The key this section is registered under in `SettingsContainer`, so the search box can offer
     * the section itself and not only the settings inside it. Derived from the route rather than
     * written out, because a hand-written second list of ten keys is a list that drifts.
     */
    val settingKey: String get() = "section_$route"
}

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
            0f,
        ),
        SettingsSection(
            SettingsDestination.TextCorrection,
            R.string.settings_section_suggestions,
            R.drawable.ic_section_suggestions,
            SettingsGroup.TYPING,
            36f,
        ),
        SettingsSection(
            SettingsDestination.GestureTyping,
            R.string.settings_screen_gesture,
            R.drawable.ic_section_glide,
            SettingsGroup.TYPING,
            72f,
        ),
        SettingsSection(
            SettingsDestination.Appearance,
            R.string.settings_section_theme,
            R.drawable.ic_section_theme,
            SettingsGroup.LOOK,
            108f,
        ),
        SettingsSection(
            SettingsDestination.Toolbar,
            R.string.settings_section_keys,
            R.drawable.ic_section_keys,
            SettingsGroup.LOOK,
            144f,
        ),
        SettingsSection(
            SettingsDestination.Feedback,
            R.string.settings_section_feedback,
            R.drawable.ic_section_feedback,
            SettingsGroup.BEHAVIOUR,
            180f,
        ),
        SettingsSection(
            SettingsDestination.Clipboard,
            R.string.settings_section_clipboard,
            R.drawable.ic_section_clipboard,
            SettingsGroup.BEHAVIOUR,
            216f,
        ),
        SettingsSection(
            SettingsDestination.Expander,
            R.string.settings_screen_expander,
            R.drawable.ic_section_expander,
            SettingsGroup.BEHAVIOUR,
            252f,
        ),
        SettingsSection(
            SettingsDestination.Advanced,
            R.string.settings_screen_advanced,
            R.drawable.ic_section_advanced,
            SettingsGroup.SYSTEM,
            288f,
        ),
        SettingsSection(
            SettingsDestination.About,
            R.string.settings_screen_about,
            R.drawable.ic_section_about,
            SettingsGroup.SYSTEM,
            324f,
        ),
    )
}

/**
 * Whether the gesture-data row is still worth showing.
 *
 * Lifted out of the old home screen, where this condition sat inline, so it can be checked without
 * one: the gathering window closes on 1 Jan 2027 and the row goes two weeks later. That is a
 * date-dependent disappearance nobody will think to verify in January.
 *
 * The row now sits inside gesture typing rather than beside it on the home screen, so when it goes
 * it leaves no gap -- and the two rows stop sharing an icon, which was half of what made the old
 * home screen look like filler.
 *
 * The library matters as much as the date. GestureAvailability says why: the NLnet project gathers
 * data about the closed gesture library specifically, so on a build without it there is nothing to
 * contribute and the row asks for something nobody can use. The old home row had this condition
 * and the move off the home screen dropped it.
 */
fun showGestureDataRow(
    now: Long = System.currentTimeMillis(),
    haveGestureLib: Boolean = JniUtils.sHaveGestureLib,
): Boolean = haveGestureLib && now < END_DATE_EPOCH_MILLIS + TWO_WEEKS_IN_MILLIS

/**
 * The languages this keyboard is set up to type, as the Languages row's subtitle.
 *
 * The old home screen printed this and the first list-driven version of the rows had no room for
 * it. On a phone set up for two languages at once it is the one line on the home screen that
 * answers a question rather than naming a screen.
 *
 * Null rather than an empty string when there are none, so the row has no blank second line.
 */
fun enabledLanguagesLabel(displayNames: List<String>): String? =
    displayNames.takeIf { it.isNotEmpty() }?.joinToString(", ")
