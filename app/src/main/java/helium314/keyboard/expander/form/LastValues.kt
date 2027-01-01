// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.expander.form

import android.annotation.SuppressLint
import android.content.Context
import android.view.inputmethod.EditorInfo
import helium314.keyboard.backup.replaceText
import helium314.keyboard.compat.isDeviceLocked
import helium314.keyboard.expander.Snippet
import helium314.keyboard.latin.LatinIME
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.DeviceProtectedUtils
import helium314.keyboard.latin.utils.InputTypeUtils
import helium314.keyboard.latin.utils.Log
import kotlinx.serialization.json.Json
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * What the user last put into each `{input last:…}` field, by snippet and label.
 *
 * This is text a person typed, so where it lives is the point. It has a file of its own and is
 * never a preference: Android's backup, the automatic one and the snippet export all take
 * preferences, while a file goes into a backup only when `BackupContents` names it, which it does
 * not. Nothing here is logged either, not even the text of a failure, because a JSON error quotes
 * the input it failed on.
 */
object LastValues {
    private const val TAG = "LastValues"
    internal const val FILE_NAME = "snippet-last-values.json"

    /** Longer than any form answer worth repeating. A longer one is not remembered at all, since
     *  offering the first part of it would be offering something nobody typed. */
    internal const val MAX_LENGTH = 200

    /** Lowercased trigger, as triggers are unique ignoring case, to label to value. */
    private var cache: Map<String, Map<String, String>>? = null

    private val writer = Executors.newSingleThreadExecutor { task ->
        Thread(task, "snippet-last-values").apply { isDaemon = true }
    }

    private fun file(context: Context) = File(DeviceProtectedUtils.getFilesDir(context), FILE_NAME)

    @Synchronized
    private fun all(context: Context): Map<String, Map<String, String>> = cache ?: run {
        val file = file(context)
        val read = if (!file.isFile) emptyMap() else runCatching {
            Json.decodeFromString<Map<String, Map<String, String>>>(file.readText())
        }.getOrElse {
            Log.e(TAG, "could not read $FILE_NAME: ${it.javaClass.simpleName}")
            // What cannot be read could not be forgotten either, so it does not stay.
            file.delete()
            emptyMap()
        }
        read.also { cache = it }
    }

    /** What is remembered for [trigger], whatever the state of the phone. */
    fun of(context: Context, trigger: String): Map<String, String> =
        all(context)[trigger.lowercase()].orEmpty()

    /** What a form opening now may start with: nothing on a locked phone. */
    fun offered(context: Context, trigger: String): Map<String, String> =
        if (isDeviceLocked(context)) emptyMap() else of(context, trigger)

    fun hasAny(context: Context): Boolean = all(context).isNotEmpty()

    /**
     * Whether the field being typed in may leave anything behind.
     *
     * The app's own request is read from the live editor. `SettingsValues.mIncognitoModeEnabled`
     * covers it too, but is rebuilt only when the kind of field changes, and for number fields it
     * never looks at the request at all.
     */
    @SuppressLint("InlinedApi") // a constant: before Android 8 no app sets it, so the check finds nothing
    private fun mayRemember(context: Context): Boolean {
        val field = (context as? LatinIME)?.currentInputEditorInfo ?: return false
        return field.imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING == 0 &&
            !Settings.getValues().mIncognitoModeEnabled &&
            !InputTypeUtils.isAnyPasswordInputType(field.inputType) &&
            !isDeviceLocked(context)
    }

    /** Called once the text is in the field, with the answers to the fields that say `last`. */
    fun remember(context: Context, trigger: String, answers: Map<String, String>) {
        if (answers.isEmpty() || !mayRemember(context)) return
        val kept = of(context, trigger) - answers.keys +
            answers.filterValues { it.isNotEmpty() && it.length <= MAX_LENGTH }
        change(context) { it + (trigger.lowercase() to kept) }
    }

    /**
     * Follows an edited snippet: the values move with its trigger, and those of fields that no
     * longer ask for them go.
     */
    fun onSaved(context: Context, original: Snippet?, updated: Snippet) {
        val labels = SnippetFormParser.fields(updated.expansion).filter { it.last }.map { it.label }.toSet()
        val from = (original ?: updated).trigger.lowercase()
        change(context) { all ->
            all - from - updated.trigger.lowercase() +
                (updated.trigger.lowercase() to all[from].orEmpty().filterKeys { it in labels })
        }
    }

    fun forget(context: Context, trigger: String) = change(context) { it - trigger.lowercase() }

    fun forgetAll(context: Context) = change(context) { emptyMap() }

    @Synchronized
    private fun change(context: Context, edit: (Map<String, Map<String, String>>) -> Map<String, Map<String, String>>) {
        val before = all(context)
        val after = edit(before).filterValues { it.isNotEmpty() }
        if (after == before) return
        cache = after
        val file = file(context)
        writer.execute {
            runCatching {
                if (after.isEmpty()) file.delete() else file.replaceText(Json.encodeToString(after))
            }.onFailure { Log.e(TAG, "could not write $FILE_NAME: ${it.javaClass.simpleName}") }
        }
    }

    internal fun waitForWrites() {
        writer.submit { }.get(10, TimeUnit.SECONDS)
    }

    @Synchronized
    internal fun dropCacheForTest() {
        cache = null
    }
}
