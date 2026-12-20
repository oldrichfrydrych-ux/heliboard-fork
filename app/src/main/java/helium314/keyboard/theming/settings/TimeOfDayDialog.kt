// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.theming.settings

import android.text.format.DateFormat
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.TimeInput
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import helium314.keyboard.settings.dialogs.ThreeButtonAlertDialog

/**
 * Picks one time of day, in minutes since midnight both in and out, so the caller never handles
 * hours. [initialMinutes] outside a day is taken modulo one day rather than refused: the only
 * callers are the two ends of the night window, read from preferences that a restored backup
 * could in principle hold anything in.
 *
 * `TimeInput` rather than `TimePicker`: the clock face wants far more height than a dialog here
 * has, and a time is quicker typed than dialled. The 12/24-hour choice follows the phone's own
 * setting, not the locale of the keyboard.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimeOfDayDialog(
    title: String,
    initialMinutes: Int,
    onDismissRequest: () -> Unit,
    onDone: (Int) -> Unit,
) {
    val ctx = LocalContext.current
    val start = ((initialMinutes % MINUTES_PER_DAY) + MINUTES_PER_DAY) % MINUTES_PER_DAY
    val state = rememberTimePickerState(
        initialHour = start / 60,
        initialMinute = start % 60,
        is24Hour = DateFormat.is24HourFormat(ctx),
    )
    ThreeButtonAlertDialog(
        onDismissRequest = onDismissRequest,
        onConfirmed = { onDone(state.hour * 60 + state.minute) },
        title = { Text(title) },
        content = { TimeInput(state = state) },
    )
}

private const val MINUTES_PER_DAY = 24 * 60
