// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.settings.sections

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import android.content.Context
import helium314.keyboard.latin.R
import helium314.keyboard.latin.utils.getStringResourceOrName
import helium314.keyboard.latin.utils.prefs
import helium314.keyboard.settings.SettingsDestination
import helium314.keyboard.theming.ThemeResolver
import helium314.keyboard.theming.ThemeSlots
import helium314.keyboard.appprofile.AppProfile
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
 * What to call the theme in the live slot, or null where naming it buys nothing.
 *
 * The preference holds an identifier -- "light" on a fresh install, because that is upstream's
 * default -- and the settings have a `theme_name_*` string for every built-in. `getStringResourceOrName`
 * therefore answers with a localised name for a built-in and with the name itself for a theme of
 * the user's own, which is how the two are told apart without a list of built-ins to keep in step.
 *
 * A built-in gets null. The slot beside it already says which half of the pair is live, and
 * "Day · Light" says the same thing twice; the localised built-in names belong in the picker,
 * where there is a choice to make. A theme the user named is worth printing, because they chose
 * that name and it is the only place on this screen their own work shows.
 */
fun themeLabel(context: Context, themeName: String?): String? {
    if (themeName == null) return null
    val resolved = themeName.getStringResourceOrName("theme_name_", context).toString()
    return if (resolved == themeName) themeName else null
}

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
    val configured = AppProfile.configuredApps(prefs).size
    val subtitle = previewSubtitle(
        slotLabel = stringResource(if (night) R.string.settings_preview_night else R.string.settings_preview_day),
        themeName = themeLabel(ctx, themeName),
        appsLabel = if (configured == 0) null
        else pluralStringResource(R.plurals.theming_per_app_count, configured, configured),
    )
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp)
            // The card is named for the appearance section, so that is where it goes. The theme
            // editor is one row inside it, and sending the user straight there would hide the
            // section the card is labelled with.
            .clickable { SettingsDestination.navigateTo(SettingsDestination.Appearance) },
    ) {
        Row(
            Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // ThemeThumbnail draws nothing at all when the theme's colours cannot be resolved --
            // an unknown built-in, or Material You below API 31 -- and a Row with nothing in its
            // first slot pulls the text across and leaves the card looking broken. The box is
            // reserved either way, so the worst case is a plain rectangle where the keyboard goes.
            Box(
                Modifier
                    .width(96.dp)
                    .height(64.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
            ) {
                ThemeThumbnail(
                    themeName = themeName ?: "",
                    night = night,
                    modifier = Modifier.width(96.dp).height(64.dp),
                )
            }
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
