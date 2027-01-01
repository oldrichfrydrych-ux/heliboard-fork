// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.settings.screens

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import helium314.keyboard.expander.Snippet
import helium314.keyboard.expander.SnippetStore
import helium314.keyboard.expander.editor.SnippetEditor
import helium314.keyboard.expander.settings.SnippetRow
import helium314.keyboard.expander.settings.SnippetsNotBackedUp
import helium314.keyboard.expander.settings.UnreadableSnippets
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
import helium314.keyboard.settings.SettingsRequest
import helium314.keyboard.settings.filePicker
import helium314.keyboard.settings.layoutIntent
import helium314.keyboard.settings.dialogs.InfoDialog
import helium314.keyboard.settings.initPreview
import helium314.keyboard.latin.utils.previewDark
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

@Composable
fun ExpanderScreen(
    onClickBack: () -> Unit,
    /**
     * The snippet the keyboard asked for, whose editor opens at once. With a new one the trigger is
     * left empty, because it is short and personal, and a guessed one is harder to notice than a
     * blank field.
     */
    request: SettingsRequest? = null,
) {
    val newSnippetText = (request as? SettingsRequest.NewSnippet)?.text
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
    val collisions = remember(refreshKey) { SnippetStore.findCollisions(ctx).isNotEmpty() }
    // Which dialog is open has to survive the activity being rebuilt -- a rotation, a theme
    // change, a resize -- or a half-written snippet is thrown away without a word. The open
    // snippet is held by its trigger rather than as a value, because a trigger is a String and
    // needs no Saver, and because looking it up again is the right answer if it has gone.
    var selectedTrigger: String? by rememberSaveable { mutableStateOf((request as? SettingsRequest.EditSnippet)?.trigger) }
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
    // version of greying them, and the warning above the list says why and offers the way out.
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

    // The editor covers the list, which stays where it was but must not be read out from under it.
    val isEditing = selected != null || showAdd
    // Under an editor that opens at once there is no list yet: composed together, the list would be
    // the one to answer the back gesture, and what is being written would be gone.
    var hasList by remember { mutableStateOf(!isEditing) }
    if (!isEditing) hasList = true
    if (hasList) Box(if (isEditing) Modifier.fillMaxSize().clearAndSetSemantics { } else Modifier.fillMaxSize()) {
        SearchScreen(
            onClickBack = onClickBack,
            title = { Text(stringResource(R.string.settings_screen_expander)) },
            menu = menuItems,
            filteredItems = { term ->
                snippets.filter { it.matches(term) }
            },
            header = {
                Column(Modifier.padding(16.dp), Arrangement.spacedBy(8.dp)) {
                    // An empty list means one of two very different things, and the user cannot tell them
                    // apart: no snippets, or snippets that would not parse. In the second case the store
                    // refuses every write to keep the stored text intact, so it is said, and there is a
                    // way out.
                    if (unreadable)
                        UnreadableSnippets(onReport = { report = it }, onStartedAgain = { refresh() })
                    // A store written before triggers ignored case can hold ;adr and ;Adr. Neither is
                    // deleted — that would be destroying the user's data to tidy up after a rule change —
                    // so it is said out loud instead, and the user decides which to keep.
                    if (collisions)
                        Text(
                            stringResource(R.string.expander_collision_warning),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                        )
                    // Not while the store is unreadable: the warning above says so, and "add one" would
                    // be wrong.
                    if (snippets.isEmpty() && !unreadable)
                        Text(
                            stringResource(R.string.expander_empty),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    if (snippets.isNotEmpty()) SnippetsNotBackedUp()
                    Text(
                        stringResource(R.string.expander_backup_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            itemContent = { snippet ->
                SnippetRow(snippet, snippets) { selectedTrigger = snippet.trigger }
            }
        )
        // No Add button while the store cannot be read: the save would be refused, and a button that
        // does nothing is worse than no button.
        if (!unreadable) {
            ExtendedFloatingActionButton(
                onClick = { showAdd = true },
                text = { Text(stringResource(R.string.expander_add_snippet)) },
                icon = { Icon(painterResource(R.drawable.ic_edit), stringResource(R.string.expander_add_snippet)) },
                modifier = Modifier.align(Alignment.BottomEnd).padding(all = 12.dp)
                    .then(Modifier.safeDrawingPadding())
            )
        }
    }
    report?.let { message ->
        InfoDialog(message) { report = null }
    }
    if (selected != null)
        SnippetEditor(selected, isNew = false) { selectedTrigger = null; refresh() }
    if (showAdd)
        SnippetEditor(Snippet("", pendingText ?: ""), isNew = true) { showAdd = false; pendingText = null; refresh() }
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
