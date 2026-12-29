// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.backup

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import helium314.keyboard.settings.dialogs.ThreeButtonAlertDialog

/**
 * Asks for a password of at least [minLength] characters, without showing it.
 *
 * [onDismissRequest] is called after [onConfirmed] too, as [ThreeButtonAlertDialog] does it.
 *
 * What is typed is in a plain `remember`, so it never gets into the saved state of the activity.
 */
@Composable
fun PasswordDialog(
    title: String,
    label: String,
    onDismissRequest: () -> Unit,
    onConfirmed: (String) -> Unit,
    description: String? = null,
    hint: String? = null,
    minLength: Int = 1,
) {
    val state = remember { TextFieldState() }
    val focusRequester = remember { FocusRequester() }
    ThreeButtonAlertDialog(
        onDismissRequest = onDismissRequest,
        onConfirmed = { onConfirmed(state.text.toString()) },
        checkOk = { state.text.length >= minLength },
        title = { Text(title) },
        content = {
            Column {
                if (description != null) {
                    Text(description)
                    Spacer(Modifier.height(6.dp))
                }
                OutlinedSecureTextField(
                    state = state,
                    modifier = Modifier.fillMaxWidth().focusRequester(focusRequester),
                    label = { Text(label) },
                    supportingText = hint?.let { { Text(it) } },
                )
                LaunchedEffect(Unit) { focusRequester.requestFocus() }
            }
        },
    )
}
