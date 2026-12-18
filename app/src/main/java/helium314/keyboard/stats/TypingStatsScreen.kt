// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.stats

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import helium314.keyboard.latin.R
import helium314.keyboard.settings.SearchSettingsScreen
import helium314.keyboard.settings.dialogs.ConfirmationDialog

/**
 * The settings entry's key.
 *
 * A real preference key rather than a `SettingsWithoutKey` entry, so the Advanced screen needs one
 * `Setting` and nothing in upstream's enum. It is never written: the screen holds no switch.
 */
const val TYPING_STATS_SETTING_KEY = "typing_stats"

/**
 * What has been counted. Numbers only; there is nothing else to show.
 *
 * Rows are the counters and columns are 7, 30 and 90 days, because the question this exists to
 * answer -- did the decoder get better -- is asked of a period rather than of a day. The days
 * themselves are what the file keeps, so a longer window can be added later without changing it.
 */
@Composable
fun TypingStatsScreen(onClickBack: () -> Unit) {
    val ctx = LocalContext.current
    var days by remember { mutableStateOf(TypingStatsStore.read(ctx)) }
    var confirming by remember { mutableStateOf(false) }

    SearchSettingsScreen(
        onClickBack = onClickBack,
        title = stringResource(R.string.typing_stats_title),
        settings = emptyList(),
    ) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp)) {
            Text(
                stringResource(R.string.typing_stats_explanation),
                style = MaterialTheme.typography.bodyMedium,
            )

            Row(Modifier.fillMaxWidth().padding(top = 20.dp, bottom = 4.dp)) {
                Cell("", weight = 3f)
                Cell(stringResource(R.string.typing_stats_window_7), bold = true)
                Cell(stringResource(R.string.typing_stats_window_30), bold = true)
                Cell(stringResource(R.string.typing_stats_window_90), bold = true)
            }
            HorizontalDivider()

            val windows = listOf(7, 30, 90).map { totals(days, it) }
            counterRows().forEach { (labelId, pick) ->
                Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Cell(stringResource(labelId), weight = 3f, start = true)
                    windows.forEach { Cell(pick(it).toString()) }
                }
            }

            if (days.isEmpty()) {
                Text(
                    stringResource(R.string.typing_stats_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(top = 16.dp),
                )
            }

            TextButton(onClick = { confirming = true }, modifier = Modifier.padding(top = 20.dp)) {
                Text(stringResource(R.string.typing_stats_delete))
            }
        }
    }

    if (confirming) ConfirmationDialog(
        onDismissRequest = { confirming = false },
        onConfirmed = {
            TypingStatsStore.clear(ctx)
            days = TypingStatsStore.read(ctx)
            confirming = false
        },
        title = { Text(stringResource(R.string.typing_stats_delete)) },
        content = { Text(stringResource(R.string.typing_stats_delete_question)) },
    )
}

/** Label and how to read it out of a summed [DayCounts]. */
private fun counterRows(): List<Pair<Int, (DayCounts) -> Int>> = listOf(
    R.string.typing_stats_swipes to { it: DayCounts -> it.swipes },
    R.string.typing_stats_swipes_undone to { it: DayCounts -> it.swipesUndone },
    R.string.typing_stats_words_typed to { it: DayCounts -> it.wordsTyped },
    R.string.typing_stats_autocorrects_reverted to { it: DayCounts -> it.autocorrectsReverted },
    R.string.typing_stats_snippets_expanded to { it: DayCounts -> it.snippetsExpanded },
    R.string.typing_stats_snippets_reverted to { it: DayCounts -> it.snippetsReverted },
)

/** The last [window] days added up, today included. */
internal fun totals(days: List<DayCounts>, window: Int): DayCounts {
    val from = TypingStatsStore.dayBack(TypingStatsStore.today(), window - 1) ?: return DayCounts("")
    return days.filter { it.day >= from }.fold(DayCounts("")) { sum, day -> sum + day.copy(day = "") }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.Cell(
    text: String,
    weight: Float = 2f,
    bold: Boolean = false,
    start: Boolean = false,
) = Text(
    text = text,
    modifier = Modifier.weight(weight),
    textAlign = if (start) TextAlign.Start else TextAlign.End,
    style = if (bold) MaterialTheme.typography.labelLarge else MaterialTheme.typography.bodyMedium,
)
