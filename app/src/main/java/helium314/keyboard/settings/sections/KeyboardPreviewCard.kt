// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.settings.sections

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import helium314.keyboard.latin.R
import helium314.keyboard.latin.utils.prefs
import helium314.keyboard.settings.SettingsDestination
import helium314.keyboard.theming.ThemeResolver
import helium314.keyboard.theming.ThemeSlots
import helium314.keyboard.theming.perapp.AppThemes
import helium314.keyboard.theming.settings.ThemeThumbnail

/**
 * The line under the keyboard preview: which slot is showing, the theme in it, and how many apps
 * have one of their own. Pure, so what it says can be tested without a screen.
 *
 * A fact that is missing is left out rather than printed as "none" -- the card is there to show
 * the keyboard, not to list what has not been set up.
 */
fun previewSubtitle(slotLabel: String, themeName: String?, appsLabel: String?): String =
    listOf(slotLabel, themeName, appsLabel)
        .filter { !it.isNullOrBlank() }
        .joinToString(" · ")

/**
 * The keyboard, at the top of the settings.
 *
 * The old home screen opened on thirteen rows of text, which is what made it feel like an
 * inventory: nothing on it said what this keyboard looks like, even though that is the thing being
 * configured. This card is the screen's subject, and tapping it goes where the look is changed.
 */
@Composable
fun KeyboardPreviewCard() {
    val ctx = LocalContext.current
    val prefs = ctx.prefs()
    val night = ThemeSlots.isNight(ctx)
    val themeName = ThemeResolver.activeThemeName(ctx, night)
    val configured = AppThemes.configuredApps(prefs).size
    val subtitle = previewSubtitle(
        slotLabel = stringResource(if (night) R.string.theming_slot_dark else R.string.theming_slot_light),
        themeName = themeName,
        appsLabel = if (configured == 0) null
        else ctx.resources.getQuantityString(R.plurals.theming_per_app_count, configured, configured),
    )
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .clickable { SettingsDestination.navigateTo(SettingsDestination.Theming) },
    ) {
        Row(
            Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ThemeThumbnail(
                themeName = themeName ?: "",
                night = night,
                modifier = Modifier.width(96.dp).height(64.dp),
            )
            Column(Modifier.padding(start = 12.dp)) {
                Text(
                    stringResource(R.string.settings_section_theme),
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
