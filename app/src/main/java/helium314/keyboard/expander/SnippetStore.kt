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

    /**
     * The parsed snippets, and what is derived from them, for one state of the stored string.
     *
     * Immediate mode reads the snippets on **every keystroke**, and parsing JSON that often is not
     * acceptable. Keying the cache on the raw string rather than invalidating it on write means
     * there is no invalidation to get wrong: `SharedPreferences` serves the string from memory, so
     * every writer is covered, including the settings screen and a backup restore.
     */
    private class Snapshot(
        val raw: String?,
        val snippets: List<Snippet>,
        val immediateLastChars: Set<Char>,
    )

    @Volatile
    private var snapshot: Snapshot? = null

    private fun snapshot(context: Context): Snapshot {
        val raw = context.prefs().getString(KEY_SNIPPETS, null)
        snapshot?.let { if (it.raw == raw) return it }
        val snippets = if (raw == null) emptyList()
        else runCatching { json.decodeFromString<List<Snippet>>(raw) }.getOrDefault(emptyList())
        // Both cases of each final character, because matching ignores case: a trigger stored as
        // `;dK` must still fire when it is typed `;dk`, and the gate is what the keystroke meets
        // first. One case in the set would make such a snippet silently dead for ever.
        val lastChars = snippets
            .filter { it.mode == TriggerMode.IMMEDIATE && it.trigger.isNotEmpty() }
            .flatMapTo(mutableSetOf()) {
                val last = it.trigger.last()
                listOf(last.lowercaseChar(), last.uppercaseChar())
            }
        return Snapshot(raw, snippets, lastChars).also { snapshot = it }
    }

    fun getAll(context: Context): List<Snippet> = snapshot(context).snippets

    /** The final characters of every immediate trigger. An immediate trigger can only complete on
     *  its own last character, so a keystroke outside this set cannot start an expansion and needs
     *  no further work at all. */
    fun immediateLastChars(context: Context): Set<Char> = snapshot(context).immediateLastChars

    /**
     * Lower-cased triggers held by more than one snippet.
     *
     * Uniqueness became case-insensitive when matching did, but a store written before that can
     * already hold `;adr` and `;Adr`. Dropping one of them would be destroying the user's data to
     * tidy up after a rule change, so they are reported instead and the settings screen says so.
     */
    fun findCollisions(context: Context): List<String> =
        getAll(context).groupBy { it.trigger.lowercase() }
            .filter { it.value.size > 1 }
            .keys.toList()

    private fun saveAll(context: Context, snippets: List<Snippet>) {
        context.prefs().edit { putString(KEY_SNIPPETS, json.encodeToString(snippets)) }
    }

    /** Adds [updated], or replaces [original] with it. Triggers are unique **ignoring case**,
     *  because matching ignores case: if `;adr` and `;Adr` could both exist, one of them could
     *  never be reached and the case rule would have nothing to compare against. */
    fun upsert(context: Context, original: Snippet?, updated: Snippet) {
        val list = getAll(context).toMutableList()
        if (original != null) list.remove(original)
        list.removeAll { it.trigger.equals(updated.trigger, ignoreCase = true) }
        list.add(updated)
        // A renamed trigger takes its history with it. Losing it would quietly punish tidying up,
        // and the panel's order would lie for weeks afterwards.
        if (original != null && !original.trigger.equals(updated.trigger, ignoreCase = true))
            SnippetUsage.rename(context, original.trigger, updated.trigger)
        saveAll(context, list.sortedBy { it.trigger.lowercase() })
    }

    fun delete(context: Context, snippet: Snippet) {
        SnippetUsage.forget(context, snippet.trigger)
        saveAll(context, getAll(context).filterNot { it == snippet })
    }
}
