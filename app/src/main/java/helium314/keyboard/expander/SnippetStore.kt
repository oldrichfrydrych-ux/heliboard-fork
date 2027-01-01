// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.expander

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import helium314.keyboard.expander.form.LastValues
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
 * wired into Settings.kt/Defaults.kt to get that.
 *
 * The app itself sends nothing anywhere (see CLAUDE.md: no INTERNET permission, ever). **Android's own
 * backup does carry this store off the phone**, to the user's Google account and to a new phone; the
 * rules in `res/xml/data_extraction_rules.xml` and `res/xml-v28/backup_rules.xml` allow the cloud one
 * only when it is encrypted with the screen lock.
 */
object SnippetStore {
    private const val KEY_SNIPPETS = "text_expander_snippets_json"

    /**
     * Where a stored string that would not parse is kept.
     *
     * It is the user's only copy of their snippets at that point, so it is put somewhere it
     * survives instead of being left in [KEY_SNIPPETS] to be written over. Nothing reads it back
     * from here yet; it exists so that a restore is possible at all, by a later build or by hand.
     */
    private const val KEY_SNIPPETS_UNREADABLE = "text_expander_snippets_json_unreadable"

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
        /** The stored string existed and did not parse. Distinct from an empty store, which is
         *  the other way [snippets] comes back empty and is perfectly writable. */
        val unreadable: Boolean,
    )

    @Volatile
    private var snapshot: Snapshot? = null

    private fun snapshot(context: Context): Snapshot {
        val raw = context.prefs().getString(KEY_SNIPPETS, null)
        snapshot?.let { if (it.raw == raw) return it }
        val parsed =
            if (raw == null) Result.success(emptyList())
            else decode(raw)
        val snippets = parsed.getOrDefault(emptyList())
        // A string that does not parse used to read back as an empty list, and the next write
        // then persisted that empty list over the only copy the user had. Now it is set aside
        // and every write is refused until the store reads again.
        if (raw != null && parsed.isFailure) park(context, raw)
        // Both cases of each final character, because matching ignores case: a trigger stored as
        // `;dK` must still fire when it is typed `;dk`, and the gate is what the keystroke meets
        // first. One case in the set would make such a snippet silently dead for ever.
        val lastChars = snippets
            .filter { it.mode == TriggerMode.IMMEDIATE && it.trigger.isNotEmpty() }
            .flatMapTo(mutableSetOf()) {
                val last = it.trigger.last()
                listOf(last.lowercaseChar(), last.uppercaseChar())
            }
        return Snapshot(raw, snippets, lastChars, parsed.isFailure).also { snapshot = it }
    }

    /**
     * Keeps [raw] under [KEY_SNIPPETS_UNREADABLE].
     *
     * This writes from a path the keyboard reaches on a keystroke, which is normally forbidden.
     * It happens at most once per distinct stored string: the snapshot that triggered it is
     * cached under the same string, so every later keystroke stops at the cache. Losing the
     * user's snippets is the alternative.
     */
    private fun park(context: Context, raw: String) {
        val prefs = context.prefs()
        if (prefs.getString(KEY_SNIPPETS_UNREADABLE, null) == raw) return
        prefs.edit { putString(KEY_SNIPPETS_UNREADABLE, raw) }
    }

    fun getAll(context: Context): List<Snippet> = snapshot(context).snippets

    /**
     * Whether the stored snippets could not be read.
     *
     * True means [getAll] is empty because parsing failed, **not** because there are no snippets,
     * and that every write is being refused. The settings screen says so; without that the user
     * sees an empty list and no reason for it.
     */
    fun isUnreadable(context: Context): Boolean = snapshot(context).unreadable

    /** The stored string that could not be read, or null when the store reads. */
    fun unreadableText(context: Context): String? = snapshot(context).run { raw.takeIf { unreadable } }

    /**
     * Empties a store that could not be read, so that snippets can be added and imported again.
     *
     * The text stays under [KEY_SNIPPETS_UNREADABLE], where [park] put it. A store that does read is
     * left alone: there is nothing to start again from.
     */
    fun startAgain(context: Context) {
        val raw = unreadableText(context) ?: return
        context.prefs().edit { putString(KEY_SNIPPETS_UNREADABLE, raw).remove(KEY_SNIPPETS) }
    }

    /**
     * Whether what [prefs] hold would read, without touching or remembering any of it. For a restore,
     * which has to know before it lets go of the snippets that were there.
     */
    fun canBeRead(prefs: SharedPreferences): Boolean =
        prefs.getString(KEY_SNIPPETS, null)?.let { decode(it).isSuccess } ?: true

    private fun decode(raw: String) = runCatching { json.decodeFromString<List<Snippet>>(raw) }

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

    /** Writes [snippets], unless the stored string could not be read — in which case writing
     *  would replace snippets nobody has managed to parse with a list built from nothing. */
    private fun saveAll(context: Context, snippets: List<Snippet>) {
        if (snapshot(context).unreadable) return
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
        LastValues.onSaved(context, original, updated)
        saveAll(context, list.sortedBy { it.trigger.lowercase() })
    }

    /**
     * Appends [snippets], in one write.
     *
     * Unlike [upsert] this replaces nothing: a trigger already held stays with the snippet holding
     * it, because the caller has already decided which of its records may be added (see
     * `io.SnippetImport.merge`) and an import that overwrote one would be destroying the user's own
     * writing to save them a dialog. One write, not one per snippet, so an import either lands or
     * does not — and so a library of two hundred snippets is not two hundred rewrites of the store.
     *
     * New snippets have no usage history to carry, so there is nothing here for `SnippetUsage`.
     */
    fun addAll(context: Context, snippets: List<Snippet>) {
        if (snippets.isEmpty()) return
        saveAll(context, (getAll(context) + snippets).sortedBy { it.trigger.lowercase() })
    }

    fun delete(context: Context, snippet: Snippet) {
        SnippetUsage.forget(context, snippet.trigger)
        LastValues.forget(context, snippet.trigger)
        saveAll(context, getAll(context).filterNot { it == snippet })
    }
}
