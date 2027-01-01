// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.settings.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import helium314.keyboard.haptics.DistinctHaptics
import helium314.keyboard.latin.AudioAndHapticFeedbackManager
import helium314.keyboard.latin.R
import helium314.keyboard.latin.settings.Defaults
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.Log
import helium314.keyboard.latin.utils.getActivity
import helium314.keyboard.latin.utils.prefs
import helium314.keyboard.settings.SearchSettingsScreen
import helium314.keyboard.settings.SettingsActivity

/**
 * What the keyboard does back when a key is pressed: vibration and sound.
 *
 * One third of what upstream called "Preferences". That screen's `settings_category_input` marker
 * covered thirteen settings, of which only these five are haptics or sound -- the rest were popup
 * and hint behaviour, which belong with the keys, and a per-app language rule, which belongs with
 * the languages. Splitting along the marker would have produced a screen named for haptics holding
 * `PREF_SHOW_POPUP_HINTS`, which is the kind of untrue name this redesign exists to remove.
 *
 * The item list is a plain function of the three flags it depends on, not a block inside the
 * composable, so that "the split lost nothing" is a unit test.
 */
fun feedbackItems(
    hasVibrator: Boolean,
    vibrateOn: Boolean,
    soundOn: Boolean,
): List<Any?> = listOf(
    if (hasVibrator) Settings.PREF_VIBRATE_ON else null,
    if (hasVibrator && vibrateOn) Settings.PREF_VIBRATION_DURATION_SETTINGS else null,
    if (hasVibrator && vibrateOn) DistinctHaptics.PREF_DISTINCT_HAPTICS else null,
    if (hasVibrator && vibrateOn) Settings.PREF_VIBRATE_IN_DND_MODE else null,
    Settings.PREF_SOUND_ON,
    if (soundOn) Settings.PREF_KEYPRESS_SOUND_VOLUME else null,
)

@Composable
fun FeedbackScreen(
    onClickBack: () -> Unit,
) {
    val prefs = LocalContext.current.prefs()
    val b = (LocalContext.current.getActivity() as? SettingsActivity)?.prefChanged?.collectAsState()
    if ((b?.value ?: 0) < 0)
        Log.v("irrelevant", "stupid way to trigger recomposition on preference change")
    SearchSettingsScreen(
        onClickBack = onClickBack,
        title = stringResource(R.string.settings_section_feedback),
        settings = feedbackItems(
            hasVibrator = AudioAndHapticFeedbackManager.getInstance().hasVibrator(),
            vibrateOn = prefs.getBoolean(Settings.PREF_VIBRATE_ON, Defaults.PREF_VIBRATE_ON),
            soundOn = prefs.getBoolean(Settings.PREF_SOUND_ON, Defaults.PREF_SOUND_ON),
        ),
    )
}
