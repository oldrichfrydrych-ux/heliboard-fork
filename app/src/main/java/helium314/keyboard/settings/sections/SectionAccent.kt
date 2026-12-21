// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.settings.sections

import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.graphics.Color

/**
 * The colour that marks a group, read out of the app's Material scheme.
 *
 * Derived rather than written down, so Material You keeps working and the settings keep following
 * the system theme the way the rest of the app does. [SettingsGroup.SYSTEM] takes the neutral
 * `onSurfaceVariant` on purpose: the two rows in it are not about typing at all, and a saturated
 * accent there would compete with the three groups that are.
 *
 * Pure, and takes the scheme rather than reading it from the composition, so that "comes from the
 * scheme and not from a hex" is a unit test rather than something to check by eye.
 */
fun accentFor(group: SettingsGroup, scheme: ColorScheme): Color = when (group) {
    SettingsGroup.TYPING -> scheme.primary
    SettingsGroup.LOOK -> scheme.tertiary
    SettingsGroup.BEHAVIOUR -> scheme.secondary
    SettingsGroup.SYSTEM -> scheme.onSurfaceVariant
}

/**
 * The accent of the section the user came through, or `null` where there is none.
 *
 * `null` is the default and it means "draw the title exactly as upstream does". That matters for
 * more than tidiness: `SettingsActivity` can open straight onto the expander screen when the
 * keyboard hands clipboard text over, and on that path the home screen never composes, so nothing
 * provides a value. A colour default would paint that screen with an accent belonging to no
 * section the user ever touched.
 */
val LocalSectionAccent: ProvidableCompositionLocal<Color?> = compositionLocalOf { null }
