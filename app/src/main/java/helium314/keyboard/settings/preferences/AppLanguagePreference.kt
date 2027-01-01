// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.settings.preferences

import android.app.LocaleManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import helium314.keyboard.latin.R
import helium314.keyboard.latin.utils.NextScreenIcon

/**
 * The language of the keyboard and its settings, whatever language the phone is in. The system has
 * a list for that since Android 13, but hides it deep in its own settings.
 */
object AppLanguageSetting {
    const val KEY = "tactus_app_language"
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
@Composable
fun AppLanguagePreference() {
    val context = LocalContext.current
    Preference(
        name = stringResource(R.string.tactus_app_language),
        description = chosenLanguage(context) ?: stringResource(R.string.tactus_app_language_phone),
        onClick = {
            context.startActivity(Intent(Settings.ACTION_APP_LOCALE_SETTINGS, Uri.fromParts("package", context.packageName, null)))
        },
    ) { NextScreenIcon() }
}

/** In its own words, or null while the app follows the phone. */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private fun chosenLanguage(context: Context): String? {
    val chosen = context.getSystemService(LocaleManager::class.java)?.applicationLocales ?: return null
    if (chosen.isEmpty) return null
    return chosen[0].getDisplayLanguage(chosen[0]).replaceFirstChar { it.titlecase(chosen[0]) }
}
