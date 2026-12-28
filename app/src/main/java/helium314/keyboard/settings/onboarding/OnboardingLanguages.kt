// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.settings.onboarding

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import helium314.keyboard.latin.R
import helium314.keyboard.latin.common.LocaleUtils.localizedDisplayName
import helium314.keyboard.latin.utils.Log
import helium314.keyboard.latin.utils.locale
import helium314.keyboard.settings.dictionaryFilePicker
import helium314.keyboard.settings.layoutIntent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * The step between switching to the keyboard and being done: a dictionary for a language that has
 * none, and English beside it. See [LanguageSetup] for when it is shown.
 *
 * Nothing here is required. "Continue" is always there, because the keyboard types without a
 * dictionary too and the download may have to wait.
 */
@Composable
internal fun LanguagesStep(onContinue: () -> Unit) {
    val ctx = LocalContext.current
    val resources = LocalResources.current
    val uriHandler = LocalUriHandler.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var missing by remember { mutableStateOf(LanguageSetup.withoutDictionary(ctx)) }
    var beside by remember { mutableStateOf(LanguageSetup.besideEnglish(ctx)) }
    // The import dialog closes the same way whether it added a file or not, so look for the result,
    // as the previous step does for the system's keyboard picker.
    LaunchedEffect(missing, lifecycleOwner) {
        if (missing == null) return@LaunchedEffect
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                delay(IMPORT_POLL_MS)
                missing = withContext(Dispatchers.IO) { LanguageSetup.withoutDictionary(ctx) }
            }
        }
    }
    val picker = dictionaryFilePicker(missing)

    Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(12.dp)) {
        val lacking = missing
        val language = (lacking ?: beside?.locale())?.localizedDisplayName(resources).orEmpty()
        OnboardingStepCard(
            title = stringResource(R.string.setup_languages_title),
            instruction = stringResource(
                if (lacking != null) R.string.setup_languages_no_dictionary else R.string.setup_languages_ready,
                language,
            ),
            icon = painterResource(R.drawable.ic_settings_languages)
        )
        if (lacking != null) {
            OnboardingPrimaryAction(
                text = stringResource(R.string.setup_languages_download),
                onClick = {
                    try {
                        uriHandler.openUri(LanguageSetup.downloadLink(lacking, ctx))
                    } catch (e: Exception) { // no browser
                        Log.w("LanguagesStep", "could not open the dictionary link", e)
                    }
                }
            )
            OnboardingSecondaryAction(
                text = stringResource(R.string.setup_languages_import),
                onClick = { picker.launch(layoutIntent) }
            )
        }
        beside?.let { subtype ->
            EnglishSwitch(
                language = subtype.locale().localizedDisplayName(resources),
                checked = LanguageSetup.hasEnglishBeside(subtype)
            ) {
                LanguageSetup.setEnglishBeside(ctx, subtype, it)
                beside = LanguageSetup.besideEnglish(ctx)
            }
        }
        if (lacking == null)
            OnboardingPrimaryAction(text = stringResource(R.string.setup_languages_continue), onClick = onContinue)
        else
            OnboardingSecondaryAction(text = stringResource(R.string.setup_languages_continue), onClick = onContinue)
    }
}

/** The whole row is the switch, so there is one thing to hit and one thing a screen reader reads. */
@Composable
private fun EnglishSwitch(language: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Surface(shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surfaceContainer) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .toggleable(checked, role = Role.Switch, onValueChange = onChange)
                .padding(20.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.setup_languages_english),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = stringResource(R.string.setup_languages_english_summary, language),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Switch(checked = checked, onCheckedChange = null)
        }
    }
}

private const val IMPORT_POLL_MS = 500L
