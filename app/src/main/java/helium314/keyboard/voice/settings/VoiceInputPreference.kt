// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.voice.settings

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.provider.Settings.ACTION_INPUT_METHOD_SETTINGS
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.LifecycleResumeEffect
import helium314.keyboard.latin.R
import helium314.keyboard.settings.Setting
import helium314.keyboard.settings.dialogs.ThreeButtonAlertDialog
import helium314.keyboard.settings.preferences.Preference
import helium314.keyboard.voice.VoiceInput

const val VOICE_INPUT_SETTING = "voice_input"

/** The row that says which app the microphone key opens, or why there is no such key. */
fun createVoiceInputSetting(context: Context) =
    Setting(context, VOICE_INPUT_SETTING, R.string.voice, R.string.voice_input_search) { VoiceInputPreference(it) }

@Composable
private fun VoiceInputPreference(setting: Setting) {
    val ctx = LocalContext.current
    var state by remember { mutableStateOf(VoiceInput.describe(ctx)) }
    var showDialog by rememberSaveable { mutableStateOf(false) }
    // The list is changed in the system settings, so it is read again on the way back from there.
    LifecycleResumeEffect(Unit) {
        state = VoiceInput.describe(ctx)
        onPauseOrDispose { }
    }
    Preference(name = setting.title, description = state, onClick = { showDialog = true })
    if (showDialog)
        ThreeButtonAlertDialog(
            onDismissRequest = { showDialog = false },
            onConfirmed = { openKeyboardList(ctx) },
            confirmButtonText = stringResource(R.string.voice_input_open_list),
            cancelButtonText = stringResource(R.string.dialog_close),
            title = { Text(setting.title) },
            content = { Text(stringResource(R.string.voice_input_explanation)) },
            scrollContent = true,
        )
}

internal fun openKeyboardList(context: Context) {
    try {
        context.startActivity(Intent(ACTION_INPUT_METHOD_SETTINGS))
    } catch (_: ActivityNotFoundException) {
        // Android allows a system without this screen; there is nowhere else to send the user
    }
}
