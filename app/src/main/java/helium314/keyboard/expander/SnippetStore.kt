// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.expander

import android.content.Context
import androidx.core.content.edit
import helium314.keyboard.latin.utils.prefs
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Stores the user's text-expander snippets and the feature's on/off switch.
 *
 * Everything is kept in HeliBoard's own device-protected SharedPreferences (via [prefs], the
 * same store [helium314.keyboard.latin.settings.Settings] uses), just under keys private to this
 * feature. That means: it stays available before the device is unlocked (important for an IME),
 * it rides along with whatever backup/restore HeliBoard already has, and nothing new had to be
 * wired into Settings.kt/Defaults.kt to get that. No data ever leaves the device (see CLAUDE.md:
 * no INTERNET permission, ever).
 */
object SnippetStore {
    private const val KEY_SNIPPETS = "text_expander_snippets_json"
    private const val KEY_ENABLED = "text_expander_enabled"
    private val json = Json { ignoreUnknownKeys = true }

    fun isEnabled(context: Context): Boolean =
        context.prefs().getBoolean(KEY_ENABLED, true)

    fun setEnabled(context: Context, enabled: Boolean) {
        context.prefs().edit { putBoolean(KEY_ENABLED, enabled) }
    }

    fun getAll(context: Context): List<Snippet> {
        val raw = context.prefs().getString(KEY_SNIPPETS, null) ?: return emptyList()
        return runCatching { json.decodeFromString<List<Snippet>>(raw) }.getOrDefault(emptyList())
    }

    private fun saveAll(context: Context, snippets: List<Snippet>) {
        context.prefs().edit { putString(KEY_SNIPPETS, json.encodeToString(snippets)) }
    }

    /** Adds [updated], or replaces [original] with it. Triggers are unique: adding a snippet
     *  whose trigger matches an existing one (other than [original]) replaces that one too. */
    fun upsert(context: Context, original: Snippet?, updated: Snippet) {
        val list = getAll(context).toMutableList()
        if (original != null) list.remove(original)
        list.removeAll { it.trigger == updated.trigger }
        list.add(updated)
        saveAll(context, list.sortedBy { it.trigger.lowercase() })
    }

    fun delete(context: Context, snippet: Snippet) {
        saveAll(context, getAll(context).filterNot { it == snippet })
    }
}
