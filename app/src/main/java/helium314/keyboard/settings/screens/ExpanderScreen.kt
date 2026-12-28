// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.settings.screens

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import helium314.keyboard.expander.ExpanderEngine
import helium314.keyboard.expander.ImmediateRefusal
import helium314.keyboard.expander.Snippet
import helium314.keyboard.expander.TriggerMode
import helium314.keyboard.expander.SnippetStore
import helium314.keyboard.expander.settings.SnippetAppsField
import helium314.keyboard.expander.settings.SnippetFormProblems
import helium314.keyboard.expander.form.LastValues
import helium314.keyboard.expander.io.EspansoImport
import helium314.keyboard.expander.io.EspansoSkip
import helium314.keyboard.expander.io.EspansoSkipReason
import helium314.keyboard.expander.io.SkipReason
import helium314.keyboard.expander.io.Skipped
import helium314.keyboard.expander.io.SnippetFile
import helium314.keyboard.expander.io.SnippetFileRead
import helium314.keyboard.expander.io.SnippetImport
import helium314.keyboard.latin.R
import helium314.keyboard.latin.utils.IntentUtils
import helium314.keyboard.latin.utils.Theme
import helium314.keyboard.settings.SearchScreen
import helium314.keyboard.settings.filePicker
import helium314.keyboard.settings.layoutIntent
import helium314.keyboard.settings.dialogs.InfoDialog
import helium314.keyboard.settings.dialogs.ThreeButtonAlertDialog
import helium314.keyboard.settings.initPreview
import helium314.keyboard.latin.utils.previewDark
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

@Composable
fun ExpanderScreen(
    onClickBack: () -> Unit,
    /**
     * Tactus (F8): a clipboard entry the user asked to turn into a snippet. Not null means the add
     * dialog opens at once with this in its expansion field; the trigger is left empty, because a
     * trigger is short and personal and a guessed one is harder to notice than a blank field.
     */
    newSnippetText: String? = null,
) {
    val ctx = LocalContext.current
    // Resources, not ctx.getString, for anything read inside a picker callback: lint rejects
    // LocalContext.current.getString as not configuration-aware (LocalContextGetResourceValueCall),
    // and a callback cannot call stringResource because it is not a composable scope.
    val res = LocalResources.current
    // bump to force re-reading snippets from storage after an add/edit/delete or enable toggle
    var refreshKey by remember { mutableIntStateOf(0) }
    val snippets = remember(refreshKey) { SnippetStore.getAll(ctx) }
    var enabled by remember(refreshKey) { mutableStateOf(SnippetStore.isEnabled(ctx)) }
    val unreadable = remember(refreshKey) { SnippetStore.isUnreadable(ctx) }
    // Which dialog is open has to survive the activity being rebuilt -- a rotation, a theme
    // change, a resize -- or a half-written snippet is thrown away without a word. The open
    // snippet is held by its trigger rather than as a value, because a trigger is a String and
    // needs no Saver, and because looking it up again is the right answer if it has gone.
    var selectedTrigger: String? by rememberSaveable { mutableStateOf(null) }
    val selected = selectedTrigger?.let { t -> snippets.firstOrNull { it.trigger == t } }
    // Saveable, so cancelling the dialog and then rotating does not bring it back, and so a
    // rotation while it is open does not close it -- by then [newSnippetText] is long null, the
    // holder having been emptied when the activity first read it.
    var showAdd by rememberSaveable { mutableStateOf(newSnippetText != null) }
    // The clipboard text, consumed by the dialog it opened. [newSnippetText] stays non-null for
    // the life of the composition, so without this the Add button would hand back the same
    // clipboard text every time it was tapped afterwards -- the text the user had just cancelled,
    // or just saved -- while the same button in a rebuilt activity gave an empty field.
    var pendingText: String? by rememberSaveable { mutableStateOf(newSnippetText) }

    fun refresh() { refreshKey++ }

    // F9: what the last import did, shown once in a dialog. Saveable, because the report is the
    // only place the skipped records are ever named and a rotation would take it with it.
    var report: String? by rememberSaveable { mutableStateOf(null) }

    val exportPicker = filePicker { uri ->
        val failed = runCatching {
            // "wt" truncates. Without it a provider that hands back an existing document leaves
            // the tail of the old file behind, and the export the user keeps as a backup is a
            // JSON file that will not import.
            ctx.contentResolver.openOutputStream(uri, "wt")?.use { out ->
                out.write(SnippetFile.encode(SnippetStore.getAll(ctx)).toByteArray())
            } ?: error("no output stream for the chosen file")
        }.isFailure
        // Nothing to say on success: the user chose the folder and the name themselves.
        report = if (failed) res.getString(R.string.expander_export_failed) else null
    }
    val importPicker = filePicker { uri ->
        report = when (val read = readFileText(ctx, uri)?.let { SnippetFile.decode(it) }) {
            is SnippetFileRead.Snippets -> importInto(ctx, read.snippets)
            is SnippetFileRead.TooNew ->
                res.getString(R.string.expander_import_too_new, read.version)
            else -> res.getString(R.string.expander_import_none)
        }
        refresh()
    }
    val espansoPicker = filePicker { uri ->
        val text = readFileText(ctx, uri)
        val file = text?.let { EspansoImport.read(it) }
        report = when {
            // Unreadable, and a file with no `matches:` at all, mean the same thing to the person:
            // this is not a file to import from. Saying "0 snippets added" would leave them
            // wondering which of their entries the reader disliked.
            file == null || !file.hasMatches -> res.getString(R.string.expander_import_none)
            else -> importInto(
                ctx, file.snippets,
                extraSkips = file.skipped.map { reportLine(ctx, it) },
                notes = if (file.withVariables == 0) emptyList()
                else listOf(
                    res.getQuantityString(
                        R.plurals.expander_import_variables, file.withVariables, file.withVariables
                    )
                ),
            )
        }
        refresh()
    }

    val toggleLabel = stringResource(
        if (enabled) R.string.expander_menu_disable else R.string.expander_menu_enable
    )
    val exportLabel = stringResource(R.string.expander_export)
    val importLabel = stringResource(R.string.expander_import)
    val espansoLabel = stringResource(R.string.expander_import_espanso)
    val menuItems = mutableListOf<Pair<String, () -> Unit>>(
        toggleLabel to {
            SnippetStore.setEnabled(ctx, !enabled)
            refresh()
        }
    )
    // While the store cannot be read, every write is refused and `getAll` answers with an empty
    // list. An import would look like it worked and change nothing; an export would write a file
    // saying the user owns no snippets, which is the worse of the two -- they could keep it as a
    // backup. `SearchScreen`'s menu has no disabled entry, so leaving all three out is the honest
    // version of greying them, and the warning below the list already says why.
    if (!unreadable) {
        menuItems += exportLabel to { exportPicker.launch(exportIntent(ctx)) }
        menuItems += importLabel to { importPicker.launch(layoutIntent) }
        menuItems += espansoLabel to { espansoPicker.launch(layoutIntent) }
    }
    // Offered only when there is something to forget, so the menu does not suggest that there is.
    val forgetLabel = stringResource(R.string.expander_forget_last)
    if (remember(refreshKey) { LastValues.hasAny(ctx) }) {
        menuItems += forgetLabel to {
            LastValues.forgetAll(ctx)
            report = res.getString(R.string.expander_forget_last_done)
            refresh()
        }
    }

    SearchScreen(
        onClickBack = onClickBack,
        title = { Text(stringResource(R.string.settings_screen_expander)) },
        menu = menuItems,
        filteredItems = { term ->
            snippets.filter { it.trigger.contains(term, true) || it.expansion.contains(term, true) }
        },
        header = {
            Column(Modifier.padding(16.dp), Arrangement.spacedBy(8.dp)) {
                // Not while the store is unreadable: the warning below says so, and "add one" would
                // be wrong.
                if (snippets.isEmpty() && !unreadable)
                    Text(
                        stringResource(R.string.expander_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                Text(
                    stringResource(R.string.expander_backup_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        itemContent = { snippet ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { selectedTrigger = snippet.trigger }
                    .padding(vertical = 6.dp, horizontal = 16.dp)
            ) {
                Column {
                    Text(snippet.trigger, style = MaterialTheme.typography.bodyLarge)
                    Text(
                        snippet.expansion,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1
                    )
                }
                Icon(painterResource(R.drawable.ic_edit), stringResource(R.string.expander_edit_snippet))
            }
        }
    )
    // An empty list here means one of two very different things, and the user cannot tell them
    // apart: no snippets, or snippets that would not parse. In the second case the store refuses
    // every write to keep the stored text intact, so saying nothing would leave the Save button
    // looking broken.
    if (unreadable) {
        Text(
            stringResource(R.string.expander_unreadable_warning),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
        )
    }
    // A store written before triggers ignored case can hold ;adr and ;Adr. Neither is deleted —
    // that would be destroying the user's data to tidy up after a rule change — so it is said out
    // loud instead, and the user decides which to keep.
    if (SnippetStore.findCollisions(ctx).isNotEmpty()) {
        Text(
            stringResource(R.string.expander_collision_warning),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
        )
    }
    report?.let { message ->
        InfoDialog(message) { report = null }
    }
    if (selected != null) {
        EditSnippetDialog(selected, onDismiss = { selectedTrigger = null; refresh() })
    }
    if (showAdd) {
        EditSnippetDialog(
            Snippet("", pendingText ?: ""),
            isNew = true,
            onDismiss = { showAdd = false; pendingText = null; refresh() },
        )
    }
    // No Add button while the store cannot be read: the save would be refused, and a button that
    // does nothing is worse than no button.
    if (!unreadable) {
        ExtendedFloatingActionButton(
            onClick = { showAdd = true },
            text = { Text(stringResource(R.string.expander_add_snippet)) },
            icon = { Icon(painterResource(R.drawable.ic_edit), stringResource(R.string.expander_add_snippet)) },
            modifier = Modifier.wrapContentSize(Alignment.BottomEnd).padding(all = 12.dp)
                .then(Modifier.safeDrawingPadding())
        )
    }
}

@Composable
private fun EditSnippetDialog(snippet: Snippet, isNew: Boolean = false, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    // Saveable, not plain remembered: these hold what the user has typed, and an activity rebuild
    // used to drop all three. `mode` is an enum, which is Serializable and so goes in a Bundle as
    // it is. The name and the folder are saved for the same reason -- they are typed text too, and
    // leaving them on plain `remember` would reintroduce the bug for the two newest fields.
    var trigger by rememberSaveable { mutableStateOf(snippet.trigger) }
    var expansion by rememberSaveable { mutableStateOf(snippet.expansion) }
    var mode by rememberSaveable { mutableStateOf(snippet.mode) }
    var name by rememberSaveable { mutableStateOf(snippet.name) }
    var folder by rememberSaveable { mutableStateOf(snippet.folder) }
    var apps by rememberSaveable { mutableStateOf(snippet.apps) }

    // the snippet being edited is not its own obstacle
    val others = remember { SnippetStore.getAll(ctx).filterNot { !isNew && it == snippet } }
    val trimmed = trigger.trim()

    // Why this trigger could never fire immediately, if it could not. The rules live in
    // ExpanderEngine so that they are tested with every other matching rule; this only renders
    // the answer.
    val refusal = if (mode == TriggerMode.IMMEDIATE) ExpanderEngine.immediateRefusalFor(trimmed, others) else null

    // The other direction: a trigger that *extends* an existing immediate one would stop that one
    // firing, so it is refused too. Otherwise the conflict arrives by the back door — set one
    // immediate today, add the longer one tomorrow, and the first quietly dies.
    val extendedImmediate = others.firstOrNull {
        it.mode == TriggerMode.IMMEDIATE && trimmed.length > it.trigger.length &&
            trimmed.startsWith(it.trigger, ignoreCase = true)
    }

    // Saving onto a trigger someone else holds used to delete that someone, silently: the store
    // replaces on collision by design, and nothing asked first.
    val duplicate = ExpanderEngine.duplicateTriggerIn(trimmed, others)

    val error = when {
        duplicate != null ->
            stringResource(R.string.expander_duplicate_trigger_error, duplicate.expansion)
        refusal == ImmediateRefusal.ENDS_WITH_SEPARATOR ->
            stringResource(R.string.expander_mode_immediate_separator_error)
        refusal == ImmediateRefusal.EXTENDED_BY_ANOTHER ->
            stringResource(R.string.expander_mode_immediate_extended_error)
        extendedImmediate != null ->
            stringResource(R.string.expander_trigger_extends_immediate_error, extendedImmediate.trigger)
        else -> null
    }

    fun save() {
        SnippetStore.upsert(
            ctx,
            original = if (isNew) null else snippet,
            Snippet(trimmed, expansion, mode, name = name.trim(), folder = folder.trim(), apps = apps),
        )
    }

    // The trigger is the one field a new snippet always needs typed, and F8 exists to save taps:
    // arriving at a dialog that is already filled in and still having to tap into the empty field
    // would give one of them straight back. Only for a new snippet -- an edit opens with every
    // field already filled, and nothing there is more obviously next than anything else.
    val triggerFocus = remember { FocusRequester() }
    if (isNew) LaunchedEffect(Unit) { triggerFocus.requestFocus() }

    ThreeButtonAlertDialog(
        onDismissRequest = onDismiss,
        onConfirmed = { save() },
        checkOk = { trigger.isNotBlank() && expansion.isNotBlank() && error == null },
        confirmButtonText = stringResource(R.string.save),
        neutralButtonText = if (isNew) null else stringResource(R.string.delete),
        onNeutral = { SnippetStore.delete(ctx, snippet); onDismiss() },
        title = { Text(stringResource(if (isNew) R.string.expander_add_snippet else R.string.expander_edit_snippet)) },
        // A dialog window is not resized for the keyboard, so its space is taken off here; the fields then
        // scroll in what is left and the buttons stay above the keyboard.
        modifier = Modifier.windowInsetsPadding(WindowInsets.ime.exclude(WindowInsets.systemBars)),
        scrollContent = true,
        content = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                TextField(
                    value = trigger,
                    onValueChange = { trigger = it },
                    modifier = Modifier.fillMaxWidth().focusRequester(triggerFocus),
                    singleLine = true,
                    label = { Text(stringResource(R.string.expander_trigger_hint)) },
                )
                TextField(
                    value = expansion,
                    onValueChange = { expansion = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.expander_expansion_hint)) },
                    keyboardActions = KeyboardActions { if (trigger.isNotBlank() && expansion.isNotBlank() && error == null) { save(); onDismiss() } }
                )
                // Both optional, and both only ever shown in the panel: a snippet with neither
                // behaves exactly as it did before this feature.
                TextField(
                    value = name,
                    onValueChange = { name = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text(stringResource(R.string.expander_name_hint)) },
                )
                TextField(
                    value = folder,
                    onValueChange = { folder = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text(stringResource(R.string.expander_folder_hint)) },
                )
                SnippetAppsField(apps) { apps = it }
                Text(
                    stringResource(R.string.expander_placeholder_help),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                SnippetFormProblems(expansion)

                Text(stringResource(R.string.expander_mode), style = MaterialTheme.typography.bodyMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = mode == TriggerMode.ON_DELIMITER,
                        onClick = { mode = TriggerMode.ON_DELIMITER },
                        label = { Text(stringResource(R.string.expander_mode_delimiter)) },
                    )
                    FilterChip(
                        selected = mode == TriggerMode.IMMEDIATE,
                        onClick = { mode = TriggerMode.IMMEDIATE },
                        label = { Text(stringResource(R.string.expander_mode_immediate)) },
                    )
                }
                if (error != null) {
                    Text(error, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                } else if (mode == TriggerMode.IMMEDIATE) {
                    Text(
                        stringResource(R.string.expander_mode_immediate_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    )
}

@Preview
@Composable
private fun Preview() {
    initPreview(LocalContext.current)
    Theme(previewDark) {
        Surface {
            ExpanderScreen(onClickBack = {})
        }
    }
}

/** `tactus-snippets-2026-12-19.json`, following the gesture-data screen's own export intent. */
private fun exportIntent(ctx: Context) =
    IntentUtils.getResolvableTypeIntent(ctx, "application/json")
        .setAction(Intent.ACTION_CREATE_DOCUMENT)
        .putExtra(
            Intent.EXTRA_TITLE,
            "tactus-snippets-" +
                SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Calendar.getInstance().time) +
                ".json",
        )

/** The chosen file's whole text, or null where it could not be read -- a file picked from a
 *  provider that has since gone away, a permission withdrawn, a directory chosen by mistake. */
private fun readFileText(ctx: Context, uri: Uri): String? =
    runCatching { ctx.contentResolver.openInputStream(uri)?.use { it.reader().readText() } }
        .getOrNull()
        // A file saved by a Windows editor can open with a byte order mark, which neither the JSON
        // parser nor the espanso reader would see past -- the import would simply do nothing.
        ?.removePrefix("\uFEFF")

/**
 * Merges [incoming] into the store, writes what may be added, and builds the report.
 *
 * [extraSkips] are report lines the caller already rendered -- the espanso reader's own skipped
 * entries, which were never snippets and so never reached [SnippetImport]. [notes] are closing
 * paragraphs, such as the count of imported snippets carrying espanso variables.
 */
private fun importInto(
    ctx: Context,
    incoming: List<Snippet>,
    extraSkips: List<String> = emptyList(),
    notes: List<String> = emptyList(),
): String {
    val result = SnippetImport.merge(SnippetStore.getAll(ctx), incoming)
    SnippetStore.addAll(ctx, result.added)
    val skips = result.skipped.map { reportLine(ctx, it) } + extraSkips
    return buildString {
        append(ctx.resources.getQuantityString(R.plurals.expander_import_added, result.added.size, result.added.size))
        if (skips.isNotEmpty()) {
            append("\n\n").append(ctx.getString(R.string.expander_import_skipped, skips.size))
            skips.forEach { append('\n').append(it) }
        }
        if (result.demoted.isNotEmpty())
            append("\n\n").append(
                ctx.resources.getQuantityString(
                    R.plurals.expander_import_demoted, result.demoted.size, result.demoted.size
                )
            )
        notes.forEach { append("\n\n").append(it) }
    }
}

private fun reportLine(ctx: Context, skipped: Skipped): String = when (skipped.reason) {
    SkipReason.DUPLICATE_TRIGGER -> ctx.getString(
        R.string.expander_import_skipped_duplicate, skipped.label, skipped.heldBy
    )
    SkipReason.BLANK_TRIGGER, SkipReason.BLANK_EXPANSION ->
        ctx.getString(R.string.expander_import_skipped_blank, skipped.label)
}

private fun reportLine(ctx: Context, skip: EspansoSkip): String = when (skip.reason) {
    EspansoSkipReason.MULTIPLE_TRIGGERS ->
        ctx.getString(R.string.expander_import_skipped_triggers, skip.label)
    EspansoSkipReason.NOT_PLAIN_TEXT ->
        ctx.getString(R.string.expander_import_skipped_not_text, skip.label)
    EspansoSkipReason.UNRECOGNISED ->
        ctx.getString(R.string.expander_import_skipped_unreadable, skip.label)
}
