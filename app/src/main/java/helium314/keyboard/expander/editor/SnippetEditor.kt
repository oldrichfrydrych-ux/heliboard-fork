// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.expander.editor

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import helium314.keyboard.expander.ExpanderEngine
import helium314.keyboard.expander.ImmediateRefusal
import helium314.keyboard.expander.Snippet
import helium314.keyboard.expander.SnippetStore
import helium314.keyboard.expander.TriggerMode
import helium314.keyboard.expander.form.FormField
import helium314.keyboard.expander.form.SnippetFormParser
import helium314.keyboard.expander.settings.SnippetAppsField
import helium314.keyboard.expander.settings.SnippetFormProblems
import helium314.keyboard.latin.R
import helium314.keyboard.settings.dialogs.ConfirmationDialog

/**
 * Writes one snippet, over the whole screen: the trigger, the text, buttons for everything that can
 * be put into it, and what would come out.
 *
 * All that is typed is saveable, because a rotation or a change of theme builds the activity anew.
 */
@Composable
fun SnippetEditor(snippet: Snippet, isNew: Boolean, onClose: () -> Unit) {
    val context = LocalContext.current
    var trigger by rememberSaveable { mutableStateOf(snippet.trigger) }
    var text by rememberSaveable(stateSaver = TextFieldValue.Saver) {
        mutableStateOf(TextFieldValue(snippet.expansion, TextRange(snippet.expansion.length)))
    }
    var mode by rememberSaveable { mutableStateOf(snippet.mode) }
    var name by rememberSaveable { mutableStateOf(snippet.name) }
    var folder by rememberSaveable { mutableStateOf(snippet.folder) }
    var apps by rememberSaveable { mutableStateOf(snippet.apps) }
    var showsMore by rememberSaveable { mutableStateOf(false) }
    var inserting: InsertKind? by rememberSaveable { mutableStateOf(null) }
    var asksToDiscard by rememberSaveable { mutableStateOf(false) }
    var asksToDelete by rememberSaveable { mutableStateOf(false) }

    // the snippet being edited is not its own obstacle
    val others = remember { SnippetStore.getAll(context).filterNot { !isNew && it == snippet } }
    val written = Snippet(trigger.trim(), text.text, mode, name.trim(), folder.trim(), apps)
    val error = problemWith(written, others)
    val canSave = trigger.isNotBlank() && text.text.isNotBlank() && error == null

    fun close() {
        if (written == snippet) onClose() else asksToDiscard = true
    }
    BackHandler { close() }

    // The trigger is the one field that a new snippet always needs typed.
    val triggerFocus = remember { FocusRequester() }
    if (isNew) LaunchedEffect(Unit) { triggerFocus.requestFocus() }

    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().safeDrawingPadding()) {
            Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 4.dp, end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = ::close) { Icon(painterResource(R.drawable.ic_close), stringResource(R.string.dialog_close)) }
                Text(
                    stringResource(if (isNew) R.string.tactus_editor_new else R.string.expander_edit_snippet),
                    Modifier.weight(1f).padding(horizontal = 8.dp).semantics { heading() },
                    style = MaterialTheme.typography.titleLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!isNew) IconButton(onClick = { asksToDelete = true }) {
                    Icon(painterResource(R.drawable.ic_bin), stringResource(R.string.delete))
                }
                Button(enabled = canSave, onClick = {
                    SnippetStore.upsert(context, if (isNew) null else snippet, written)
                    onClose()
                }) { Text(stringResource(R.string.save)) }
            }
            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp),
                Arrangement.spacedBy(12.dp),
            ) {
                TextField(
                    value = trigger,
                    onValueChange = { trigger = it },
                    modifier = Modifier.fillMaxWidth().focusRequester(triggerFocus),
                    singleLine = true,
                    isError = error != null,
                    label = { Text(stringResource(R.string.tactus_editor_trigger)) },
                    supportingText = error?.let { { Text(it) } },
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false),
                )
                Label(stringResource(R.string.tactus_editor_text))
                ChipTextField(text, { text = it }, stringResource(R.string.tactus_editor_text))
                SnippetFormProblems(text.text)

                Label(stringResource(R.string.tactus_editor_insert))
                InsertButtons(
                    onAsk = { inserting = it },
                    onClipboard = { text = Chips.insert(text, "{clipboard}") },
                    onCursor = { text = Chips.insertCursorPlace(text) },
                )

                if (text.text.isNotBlank()) {
                    Label(stringResource(R.string.tactus_editor_preview))
                    Preview(remember(text.text) { SnippetPreview.of(context, text.text, others) })
                }

                More(showsMore, { showsMore = !showsMore }) {
                    TextField(name, { name = it }, Modifier.fillMaxWidth(), singleLine = true,
                        label = { Text(stringResource(R.string.expander_name_hint)) })
                    TextField(folder, { folder = it }, Modifier.fillMaxWidth(), singleLine = true,
                        label = { Text(stringResource(R.string.expander_folder_hint)) })
                    SnippetAppsField(apps) { apps = it }
                    ModeChoice(mode) { mode = it }
                    Text(stringResource(R.string.expander_placeholder_help),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }

    inserting?.let { kind ->
        val labels = SnippetFormParser.fields(text.text).filter { it.kind == FormField.Kind.INPUT }.map { it.label.trim() }
        InsertDialog(kind, labels, onInsert = { text = Chips.insert(text, it) }, onDismiss = { inserting = null })
    }
    if (asksToDiscard) ConfirmationDialog(
        onDismissRequest = { asksToDiscard = false },
        onConfirmed = onClose,
        confirmButtonText = stringResource(R.string.tactus_editor_discard),
        content = { Text(stringResource(R.string.tactus_editor_discard_question)) },
    )
    if (asksToDelete) ConfirmationDialog(
        onDismissRequest = { asksToDelete = false },
        onConfirmed = { SnippetStore.delete(context, snippet); onClose() },
        confirmButtonText = stringResource(R.string.delete),
        content = { Text(stringResource(R.string.tactus_editor_delete_question, snippet.name.ifEmpty { snippet.trigger })) },
    )
}

/** Why [written] cannot be saved as it is, or null. The rules are [ExpanderEngine]'s. */
@Composable
private fun problemWith(written: Snippet, others: List<Snippet>): String? {
    val refusal = if (written.mode == TriggerMode.IMMEDIATE) ExpanderEngine.immediateRefusalFor(written.trigger, others) else null
    // The other direction: a trigger that extends an immediate one would stop that one firing.
    val extended = others.firstOrNull {
        it.mode == TriggerMode.IMMEDIATE && written.trigger.length > it.trigger.length &&
            written.trigger.startsWith(it.trigger, ignoreCase = true)
    }
    // The store replaces on collision by design, so the other snippet would be gone without a word.
    val duplicate = ExpanderEngine.duplicateTriggerIn(written.trigger, others)
    return when {
        duplicate != null -> stringResource(R.string.expander_duplicate_trigger_error, duplicate.expansion)
        refusal == ImmediateRefusal.ENDS_WITH_SEPARATOR -> stringResource(R.string.expander_mode_immediate_separator_error)
        refusal == ImmediateRefusal.EXTENDED_BY_ANOTHER -> stringResource(R.string.expander_mode_immediate_extended_error)
        extended != null -> stringResource(R.string.expander_trigger_extends_immediate_error, extended.trigger)
        else -> null
    }
}

@Composable
private fun Label(text: String) =
    Text(text, Modifier.semantics { heading() }, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
private fun InsertButtons(onAsk: (InsertKind) -> Unit, onClipboard: () -> Unit, onCursor: () -> Unit) =
    FlowRow(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        maxItemsInEachRow = 2,
    ) {
        val half = Modifier.weight(1f)
        InsertButton(R.string.tactus_insert_date, R.drawable.ic_insert_date, half) { onAsk(InsertKind.DATE) }
        InsertButton(R.string.tactus_insert_question, R.drawable.ic_insert_question, half) { onAsk(InsertKind.QUESTION) }
        InsertButton(R.string.tactus_insert_choice, R.drawable.ic_insert_choice, half) { onAsk(InsertKind.CHOICE) }
        InsertButton(R.string.tactus_chip_clipboard, R.drawable.ic_clipboard_lines, half, onClipboard)
        InsertButton(R.string.tactus_chip_cursor, R.drawable.ic_insert_cursor, half, onCursor)
        InsertButton(R.string.tactus_insert_sum, R.drawable.ic_insert_sum, half) { onAsk(InsertKind.SUM) }
    }

@Composable
private fun InsertButton(name: Int, @DrawableRes icon: Int, modifier: Modifier, onClick: () -> Unit) =
    Surface(onClick, modifier, shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Row(Modifier.heightIn(min = 48.dp).padding(horizontal = 12.dp, vertical = 8.dp),
            Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            Icon(painterResource(icon), null, tint = MaterialTheme.colorScheme.primary)
            Text(stringResource(name), style = MaterialTheme.typography.bodyMedium)
        }
    }

@Composable
private fun Preview(parts: List<SnippetPreview.Part>) =
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceContainerLow) {
        val asked = SpanStyle(color = MaterialTheme.colorScheme.primary, textDecoration = TextDecoration.Underline)
        Text(
            buildAnnotatedString { for (part in parts) if (part.isAsked) withStyle(asked) { append(part.text) } else append(part.text) },
            Modifier.padding(16.dp),
            style = MaterialTheme.typography.bodyLarge,
        )
    }

@Composable
private fun More(isOpen: Boolean, onClick: () -> Unit, content: @Composable () -> Unit) {
    val state = stringResource(if (isOpen) R.string.tactus_editor_less else R.string.tactus_editor_more)
    Row(
        Modifier.fillMaxWidth().clickable(onClickLabel = state, role = Role.Button, onClick = onClick).heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(stringResource(R.string.tactus_editor_rest), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        Icon(painterResource(R.drawable.ic_arrow_left), null, Modifier.rotate(if (isOpen) 90f else -90f))
    }
    if (isOpen) content()
}

@Composable
private fun ModeChoice(mode: TriggerMode, onChoose: (TriggerMode) -> Unit) = Column {
    Text(stringResource(R.string.expander_mode), style = MaterialTheme.typography.bodyMedium)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(mode == TriggerMode.ON_DELIMITER, { onChoose(TriggerMode.ON_DELIMITER) },
            { Text(stringResource(R.string.expander_mode_delimiter)) })
        FilterChip(mode == TriggerMode.IMMEDIATE, { onChoose(TriggerMode.IMMEDIATE) },
            { Text(stringResource(R.string.expander_mode_immediate)) })
    }
    if (mode == TriggerMode.IMMEDIATE) Text(stringResource(R.string.expander_mode_immediate_note),
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}
