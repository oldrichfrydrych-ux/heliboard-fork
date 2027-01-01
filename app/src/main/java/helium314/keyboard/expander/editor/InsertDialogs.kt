// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.expander.editor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import helium314.keyboard.expander.resolvePlaceholders
import helium314.keyboard.latin.R
import helium314.keyboard.settings.dialogs.ThreeButtonAlertDialog

/** The insert buttons that have to ask something first. */
enum class InsertKind { DATE, QUESTION, CHOICE, SUM }

/** Asks what [kind] needs and hands over the placeholder. [labels] are the questions in the text. */
@Composable
fun InsertDialog(kind: InsertKind, labels: List<String>, onInsert: (String) -> Unit, onDismiss: () -> Unit) = when (kind) {
    InsertKind.DATE -> DateDialog(onInsert, onDismiss)
    InsertKind.QUESTION -> QuestionDialog(onInsert, onDismiss)
    InsertKind.CHOICE -> ChoiceDialog(onInsert, onDismiss)
    InsertKind.SUM -> SumDialog(labels, onInsert, onDismiss)
}

@Composable
private fun AskingDialog(title: Int, placeholder: String?, onInsert: (String) -> Unit, onDismiss: () -> Unit, content: @Composable () -> Unit) =
    ThreeButtonAlertDialog(
        onDismissRequest = onDismiss,
        onConfirmed = { placeholder?.let(onInsert) },
        checkOk = { placeholder != null },
        confirmButtonText = stringResource(R.string.tactus_insert_confirm),
        title = { Text(stringResource(title)) },
        scrollContent = true,
        content = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { content() } },
    )

private val DATES = listOf("", "d. MMMM yyyy", "d. MMMM", "EEEE", "yyyy-MM-dd")

@Composable
private fun DateDialog(onInsert: (String) -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var chosen by rememberSaveable { mutableIntStateOf(0) }
    var days by rememberSaveable { mutableStateOf("") }
    // The last one is the time, which cannot be moved by days.
    val options = DATES.map { PlaceholderText.date(it, days) } + "{time}"
    AskingDialog(R.string.tactus_insert_date, options[chosen], onInsert, onDismiss) {
        Column {
            for ((i, option) in options.withIndex()) {
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp).selectable(chosen == i, role = Role.RadioButton) { chosen = i },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(chosen == i, null, Modifier.padding(end = 12.dp))
                    Text(resolvePlaceholders(option ?: "{date" + (if (DATES[i].isEmpty()) "" else ":" + DATES[i]) + "}", context))
                }
            }
        }
        if (chosen < DATES.size) TextField(
            value = days,
            onValueChange = { days = it },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            isError = options[chosen] == null,
            label = { Text(stringResource(R.string.tactus_insert_date_days)) },
            supportingText = { Text(stringResource(R.string.tactus_insert_date_days_help)) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone), // a number field has no minus on some keyboards
        )
    }
}

@Composable
private fun QuestionDialog(onInsert: (String) -> Unit, onDismiss: () -> Unit) {
    var label by rememberSaveable { mutableStateOf("") }
    var default by rememberSaveable { mutableStateOf("") }
    var remembers by rememberSaveable { mutableStateOf(false) }
    AskingDialog(R.string.tactus_insert_question, PlaceholderText.question(label, default, remembers), onInsert, onDismiss) {
        TextField(
            value = label,
            onValueChange = { label = it },
            modifier = Modifier.fillMaxWidth().focusRequester(focusAtOnce()),
            singleLine = true,
            label = { Text(stringResource(R.string.tactus_insert_question_label)) },
        )
        TextField(
            value = default,
            onValueChange = { default = it },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            label = { Text(stringResource(R.string.tactus_insert_question_default)) },
        )
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(remembers, role = Role.Checkbox) { remembers = it },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(remembers, null, Modifier.padding(end = 12.dp))
            Text(stringResource(R.string.tactus_insert_question_last))
        }
    }
}

@Composable
private fun ChoiceDialog(onInsert: (String) -> Unit, onDismiss: () -> Unit) {
    var options by rememberSaveable { mutableStateOf("") }
    AskingDialog(R.string.tactus_insert_choice, PlaceholderText.choice(options), onInsert, onDismiss) {
        TextField(
            value = options,
            onValueChange = { options = it },
            modifier = Modifier.fillMaxWidth().focusRequester(focusAtOnce()),
            minLines = 3,
            label = { Text(stringResource(R.string.tactus_insert_choice_options)) },
        )
    }
}

@Composable
private fun SumDialog(labels: List<String>, onInsert: (String) -> Unit, onDismiss: () -> Unit) {
    var sum by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue()) }
    AskingDialog(R.string.tactus_insert_sum, PlaceholderText.sum(sum.text, labels), onInsert, onDismiss) {
        TextField(
            value = sum,
            onValueChange = { sum = it },
            modifier = Modifier.fillMaxWidth().focusRequester(focusAtOnce()),
            singleLine = true,
            label = { Text(stringResource(R.string.tactus_insert_sum_text)) },
            supportingText = {
                Text(stringResource(if (labels.isEmpty()) R.string.tactus_insert_sum_no_labels else R.string.tactus_insert_sum_help))
            },
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (piece in labels.distinct() + listOf("+", "−", "×", "÷")) {
                AssistChip(
                    onClick = {
                        sum = TextFieldValue(sum.text.replaceRange(sum.selection.min, sum.selection.max, piece),
                            TextRange(sum.selection.min + piece.length))
                    },
                    label = { Text(piece, style = MaterialTheme.typography.bodyLarge) },
                )
            }
        }
    }
}

@Composable
private fun focusAtOnce(): FocusRequester {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    return focus
}
