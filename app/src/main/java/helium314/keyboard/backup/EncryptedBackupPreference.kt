// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.backup

import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import helium314.keyboard.latin.R
import helium314.keyboard.latin.utils.DeviceProtectedUtils
import helium314.keyboard.latin.utils.prefs
import helium314.keyboard.settings.Setting
import helium314.keyboard.settings.dialogs.InfoDialog
import helium314.keyboard.settings.preferences.Preference
import helium314.keyboard.settings.preferences.SwitchPreference
import helium314.keyboard.settings.preferences.afterRestore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * The encrypted backup's settings entry (T10): a switch that is off, and under it, once it is on, a
 * row to write a backup and a row to restore one.
 *
 * The switch holds no secret and guards nothing that happens by itself -- a backup is only ever
 * written when the user asks for one here. What it is for is the assignment's "off by default":
 * learned words leave the phone only after someone deliberately turned this on.
 *
 * **The file is chosen before the password is asked for, in both directions.** The other way round
 * reads better and is wrong: `rememberLauncherForActivityResult` keys its registration with
 * `rememberSaveable`, so a picker that survives the activity being recreated -- a rotation is
 * enough -- delivers its result into a new composition, where a password held in a plain `remember`
 * is gone. A backup would then have been written under the empty password, with the screen
 * reporting success. Asking afterwards means an interrupted flow writes nothing at all.
 *
 * Hidden below API 26, which is where `PBKDF2WithHmacSHA256` arrives. The phone this runs on is on
 * Android 16; `minSdk` stays 24 for the rest of the app, and this is the same guard the fork already
 * uses in `ClipboardManagerCompat`, `SwipeIndexBuildService`, `InputAttributes` and `Log`.
 */
object EncryptedBackupSetting {
    /** Also the key of the [Setting] in `AdvancedScreen`, so the search index finds the row. */
    const val KEY_ENABLED = "tactus_encrypted_backup_enabled"

    const val MIN_PASSWORD = 8

    /** API 26 for the key derivation. The option is simply absent below it. */
    val available: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O

    const val MIME = "application/octet-stream"
    const val EXTENSION = ".tactusbak"
}

private enum class Step { None, ExportPassword, ExportAgain, RestorePassword }

@Composable
fun EncryptedBackupPreference(setting: Setting) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()

    if (!EncryptedBackupSetting.available) return

    var enabled by remember { mutableStateOf(ctx.prefs().getBoolean(EncryptedBackupSetting.KEY_ENABLED, false)) }
    var step by remember { mutableStateOf(Step.None) }
    var target by remember { mutableStateOf<Uri?>(null) }
    var first by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    var restoredCount by remember { mutableStateOf<Int?>(null) }

    val mismatch = stringResource(R.string.tactus_encrypted_backup_password_mismatch)
    val written = stringResource(R.string.tactus_encrypted_backup_written)
    val wrongPassword = stringResource(R.string.tactus_encrypted_backup_wrong_password)
    val notABackup = stringResource(R.string.tactus_encrypted_backup_not_a_backup)
    val nothing = stringResource(R.string.tactus_encrypted_backup_nothing)
    val failed = stringResource(R.string.tactus_encrypted_backup_failed)
    val working = stringResource(R.string.tactus_encrypted_backup_working)

    /** What to tell the user about a failure, in their words rather than the exception's. */
    fun explain(t: Throwable): String = when (t) {
        is EncryptedBackup.WrongPasswordOrDamaged -> wrongPassword
        is EncryptedBackup.NotABackup -> notABackup
        is LearnedWordsRestore.NothingToRestore -> nothing
        else -> failed.format(t.message ?: t.javaClass.simpleName)
    }

    fun clear() {
        step = Step.None
        target = null
        first = ""
    }

    /** For an export that ends without a backup. The picker has already made the file. */
    fun discard(uri: Uri) {
        scope.launch(Dispatchers.IO) { deleteIfEmpty(ctx, uri) }
    }

    fun cancelExport() {
        val uri = target
        clear()
        uri?.let { discard(it) }
    }

    val writer = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(EncryptedBackupSetting.MIME)) { uri ->
        clear()
        if (uri == null) return@rememberLauncherForActivityResult
        target = uri
        step = Step.ExportPassword
    }

    val reader = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        clear()
        if (uri == null) return@rememberLauncherForActivityResult
        target = uri
        step = Step.RestorePassword
    }

    fun export(uri: Uri, typed: String) {
        message = working
        scope.launch {
            val secret = typed.toCharArray()
            message = withContext(Dispatchers.IO) {
                runCatching {
                    val personal = PersonalDictionaryEntries.read(ctx)
                    // "wt" truncates. Written over a longer file, "w" can leave the tail of that one, and
                    // then the backup does not open.
                    ctx.contentResolver.openOutputStream(uri, "wt")?.use { out ->
                        LearnedWordsWriter.write(
                            filesDir = ctx.filesDir,
                            personal = personal,
                            password = secret,
                            out = out,
                            protectedFilesDir = DeviceProtectedUtils.getFilesDir(ctx),
                        )
                    } ?: error("could not write to the chosen file")
                    written
                }.getOrElse {
                    deleteIfEmpty(ctx, uri)
                    explain(it)
                }
            }
            secret.fill('\u0000')
        }
    }

    fun restore(uri: Uri, typed: String) {
        message = working
        scope.launch {
            val secret = typed.toCharArray()
            val outcome = withContext(Dispatchers.IO) {
                runCatching { LearnedWordsRestore.restore(ctx, secret) { ctx.contentResolver.openInputStream(uri) } }
            }
            secret.fill('\u0000')
            outcome.onSuccess { added ->
                // Back on the main thread. restoreBackup stopped the settings listener and swapped
                // files under a keyboard that may be running; without this the restored words can
                // fail to appear and a later flush can write the old ones back over them.
                runCatching { afterRestore(ctx) }
                message = null
                restoredCount = added
            }.onFailure { message = explain(it) }
        }
    }

    Column {
        SwitchPreference(
            name = setting.title,
            key = EncryptedBackupSetting.KEY_ENABLED,
            default = false,
            description = stringResource(R.string.tactus_encrypted_backup_summary) + "\n" +
                stringResource(R.string.tactus_encrypted_backup_warning),
            onCheckedChange = { enabled = it },
        )

        if (enabled) {
            Preference(
                name = stringResource(R.string.tactus_encrypted_backup_export),
                description = stringResource(R.string.tactus_encrypted_backup_export_summary),
                onClick = { writer.launch(suggestedName()) },
            )
            Preference(
                name = stringResource(R.string.tactus_encrypted_backup_restore),
                description = stringResource(R.string.tactus_encrypted_backup_restore_summary),
                onClick = { reader.launch(arrayOf("*/*")) },
            )
        }
    }

    when (step) {
        Step.None -> Unit

        // The dialog asks to be dismissed after OK as well, when the step has already moved on.
        Step.ExportPassword -> PasswordDialog(
            title = stringResource(R.string.tactus_encrypted_backup_title),
            label = stringResource(R.string.tactus_encrypted_backup_password),
            onDismissRequest = { if (step == Step.ExportPassword) cancelExport() },
            onConfirmed = { first = it; step = Step.ExportAgain },
            description = stringResource(R.string.tactus_encrypted_backup_warning),
            hint = stringResource(R.string.tactus_encrypted_backup_password_hint),
            minLength = EncryptedBackupSetting.MIN_PASSWORD,
        )

        Step.ExportAgain -> PasswordDialog(
            title = stringResource(R.string.tactus_encrypted_backup_title),
            label = stringResource(R.string.tactus_encrypted_backup_password_again),
            onDismissRequest = { if (step == Step.ExportAgain) cancelExport() },
            onConfirmed = { again ->
                val uri = target
                val typed = first
                clear()
                when {
                    uri == null -> Unit
                    again != typed -> { message = mismatch; discard(uri) }
                    else -> export(uri, typed)
                }
            },
        )

        Step.RestorePassword -> PasswordDialog(
            title = stringResource(R.string.tactus_encrypted_backup_restore),
            label = stringResource(R.string.tactus_encrypted_backup_password),
            onDismissRequest = { clear() },
            onConfirmed = { typed ->
                val uri = target
                clear()
                if (uri != null) restore(uri, typed)
            },
        )
    }

    message?.let { text -> InfoDialog(text) { message = null } }

    restoredCount?.let { count ->
        InfoDialog(pluralStringResource(R.plurals.tactus_encrypted_backup_restored, count, count)) {
            restoredCount = null
        }
    }
}

/** `tactus-learned-2026-12-29.tactusbak`, so a folder of them sorts by date. */
private fun suggestedName(): String {
    val day = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
    return "tactus-learned-$day${EncryptedBackupSetting.EXTENSION}"
}

/**
 * Deletes the file at [uri] if there is nothing in it, so that no empty file is left looking like a
 * backup. One with something in it may be an older backup, picked to be written over, and stays.
 */
internal fun deleteIfEmpty(ctx: Context, uri: Uri) {
    runCatching {
        val size = ctx.contentResolver.openFileDescriptor(uri, "r")?.use { it.statSize }
        if (size == 0L) DocumentsContract.deleteDocument(ctx.contentResolver, uri)
    }
}
