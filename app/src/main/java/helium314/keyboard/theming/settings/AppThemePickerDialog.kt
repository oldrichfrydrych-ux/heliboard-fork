// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.theming.settings

import android.content.SharedPreferences
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.Row
import helium314.keyboard.keyboard.KeyboardTheme
import helium314.keyboard.latin.R
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.prefs
import helium314.keyboard.settings.dialogs.ThreeButtonAlertDialog

/**
 * Picks the theme one app uses for one slot, or *None*.
 *
 * Not upstream's `ColorThemePickerDialog`: that one carries rows for adding, renaming and deleting a
 * theme and navigates into the colour editor, none of which belongs in a per-app choice, and driving
 * it would mean a synthetic `Setting` outside `SettingsContainer`, which rejects duplicate keys.
 * This one only chooses.
 *
 * [selected] is the stored name, or null for *None*. [onPicked] gets null when *None* is chosen,
 * which is how a half of a pair is cleared.
 */
@Composable
fun AppThemePickerDialog(
    title: String,
    night: Boolean,
    selected: String?,
    onDismissRequest: () -> Unit,
    onPicked: (String?) -> Unit,
) {
    val ctx = LocalContext.current
    val prefs = ctx.prefs()
    // The same two sources the theme picker reads: the built-ins available for this slot, and the
    // user's own themes, which are known by the three preference prefixes their colours live under.
    val names = remember(night) { userThemeNames(prefs) + KeyboardTheme.getAvailableDefaultColors(prefs, night) }

    ThreeButtonAlertDialog(
        onDismissRequest = onDismissRequest,
        onConfirmed = { },
        confirmButtonText = null,
        cancelButtonText = stringResource(R.string.dialog_close),
        title = { Text(title) },
        scrollContent = true,
        content = {
            Column {
                ThemeRow(stringResource(R.string.theming_per_app_none), selected == null) {
                    onPicked(null)
                    onDismissRequest()
                }
                // A name this slot does not offer, but which is still a real theme, would otherwise
                // leave every radio off and hide what the half is set to. Day-only built-ins in a
                // night half are the case that reaches this.
                if (selected != null && selected !in names) {
                    ThemeRow(selected, true) { onDismissRequest() }
                }
                names.forEach { name ->
                    ThemeRow(name, name == selected) {
                        onPicked(name)
                        onDismissRequest()
                    }
                }
            }
        },
    )
}

@Composable
private fun ThemeRow(label: String, isSelected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = isSelected, onClick = onClick)
        Text(
            label,
            Modifier.padding(start = 4.dp),
            style = MaterialTheme.typography.bodyLarge,
        )
    }
}

/** The user's own theme names, known by the three preference prefixes their colours live under --
 *  the same scan `KeyboardTheme.getExistingThemeNames` does, which is private. */
internal fun userThemeNames(prefs: SharedPreferences): List<String> =
    prefs.all.keys.mapNotNullTo(sortedSetOf()) {
        when {
            it.startsWith(Settings.PREF_USER_COLORS_PREFIX) -> it.substringAfter(Settings.PREF_USER_COLORS_PREFIX)
            it.startsWith(Settings.PREF_USER_ALL_COLORS_PREFIX) -> it.substringAfter(Settings.PREF_USER_ALL_COLORS_PREFIX)
            it.startsWith(Settings.PREF_USER_MORE_COLORS_PREFIX) -> it.substringAfter(Settings.PREF_USER_MORE_COLORS_PREFIX)
            else -> null
        }
    }.toList()

/** Every theme name that can be chosen at all, either slot. What a stored per-app name is checked
 *  against when the dialog opens, so a theme deleted since does not sit in the list forever. */
internal fun knownThemeNames(prefs: SharedPreferences): Set<String> =
    userThemeNames(prefs).toMutableSet().apply {
        addAll(KeyboardTheme.getAvailableDefaultColors(prefs, false))
        addAll(KeyboardTheme.getAvailableDefaultColors(prefs, true))
        // getAvailableDefaultColors drops holoWhite unless the key style is Holo, and the style can
        // be changed back. This set only answers "is that still a real theme", so the gate does not
        // belong in it: without this line, switching the style away silently clears every per-app
        // half naming holoWhite, while a global slot naming it survives the same move.
        add(KeyboardTheme.THEME_HOLO_WHITE)
    }
