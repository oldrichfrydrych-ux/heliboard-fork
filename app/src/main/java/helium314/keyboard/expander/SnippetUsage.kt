// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.expander

import android.content.Context
import helium314.keyboard.backup.replaceText
import helium314.keyboard.latin.utils.DeviceProtectedUtils
import helium314.keyboard.latin.utils.Log
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.util.concurrent.Executors

/** How often one snippet has been used, and when it last was. */
@Serializable
data class Usage(val count: Int = 0, val lastUsed: Long = 0)

/**
 * How often each snippet is used, counted without touching the snippet store.
 *
 * ### Why this is not a field on [Snippet]
 *
 * `SnippetStore` keeps every snippet as **one JSON string in one preference**, so a count inside
 * `Snippet` would re-serialise every snippet the user owns on every expansion. The assignment
 * forbids that, and two things sit behind it:
 *
 * - `SnippetStore.snapshot` decides whether its cache is still good by comparing that raw string. A
 *   changed count changes the string, so the next keystroke would re-decode every snippet *and*
 *   recompute `immediateLastChars` -- the set the immediate-trigger gate consults on every key.
 * - F1's automatic backup schedules itself from a `SharedPreferences` change listener, and had to
 *   exclude `recent_emojis` and friends precisely because constant writes kept pushing the backup
 *   back. A preference write per expansion is that same trap.
 *
 * So: counted in memory while the user types, written to a file of its own when the input finishes.
 * A file is not a preference, so the backup listener never hears it. The same shape F2's typing
 * counters settled on, for the same two reasons.
 *
 * Everything with a rule in it is pure and tested; the file I/O is the thin part.
 */
object SnippetUsage {

    private const val FILE_NAME = "snippet-usage.json"

    /**
     * Long enough that a burst of snippets is one write, short enough that a sort order is never far
     * out of date.
     */
    private const val FLUSH_INTERVAL_MS = 30_000L

    private var lastWriteAt = 0L

    private val writer = Executors.newSingleThreadExecutor { task ->
        Thread(task, "snippet-usage").apply { isDaemon = true }
    }
    private val json = Json { ignoreUnknownKeys = true }

    /**
     * Counted but not yet written. Cleared by [flush].
     *
     * Losing these to a process death costs a few counts in a sort order, which is why nothing here
     * is worth an fsync on the typing path.
     */
    private val pending = mutableMapOf<String, Usage>()

    /**
     * What the file holds, once it has been read. The panel asks at every key it is open for.
     *
     * Good for as long as the process, because the manifest gives the keyboard and the settings one
     * between them, and nothing else writes the file.
     */
    private var onDisk: Map<String, Usage>? = null

    /**
     * Triggers are unique ignoring case and are matched ignoring case, so the count has to be too --
     * otherwise `;ADR` and `;adr` would each hold half of one snippet's history.
     */
    private fun key(trigger: String) = trigger.lowercase()

    /** Called from `TextExpanderController.remember`, the one point all expansion paths go through. */
    @Synchronized
    fun onExpanded(trigger: String, now: Long = System.currentTimeMillis()) {
        val k = key(trigger)
        val had = pending[k]
        pending[k] = Usage(
            count = (had?.count ?: 0) + 1,
            lastUsed = maxOf(had?.lastUsed ?: 0L, now),
        )
    }

    @Synchronized
    internal fun pendingFor(trigger: String): Usage? = pending[key(trigger)]

    @Synchronized
    internal fun resetForTest() {
        pending.clear()
        onDisk = null
        lastWriteAt = 0L
    }

    /**
     * What a flush does: the delta's counts add to the stored ones, and the **later** timestamp wins.
     *
     * Never moving a timestamp backwards matters when the clock of the phone is set back.
     */
    internal fun merged(stored: Map<String, Usage>, delta: Map<String, Usage>): Map<String, Usage> =
        buildMap {
            putAll(stored)
            for ((k, d) in delta) {
                val s = stored[k]
                put(
                    k,
                    if (s == null) d
                    else Usage(s.count + d.count, maxOf(s.lastUsed, d.lastUsed)),
                )
            }
        }

    /** Moves a trigger's history to its new name, adding to whatever is already there. */
    internal fun renamed(usage: Map<String, Usage>, from: String, to: String): Map<String, Usage> {
        val fromKey = key(from)
        val toKey = key(to)
        if (fromKey == toKey) return usage
        val moving = usage[fromKey] ?: return usage
        val target = usage[toKey]
        val landed =
            if (target == null) moving
            else Usage(target.count + moving.count, maxOf(target.lastUsed, moving.lastUsed))
        return usage - fromKey + (toKey to landed)
    }

    internal fun without(usage: Map<String, Usage>, trigger: String): Map<String, Usage> =
        usage - key(trigger)

    // ------- the file -------

    private fun file(context: Context) = File(DeviceProtectedUtils.getFilesDir(context), FILE_NAME)

    private fun stored(context: Context): Map<String, Usage> =
        onDisk ?: readFile(context).also { onDisk = it }

    private fun readFile(context: Context): Map<String, Usage> {
        val f = file(context)
        if (!f.isFile) return emptyMap()
        return runCatching { json.decodeFromString<Map<String, Usage>>(f.readText()) }
            .getOrElse {
                Log.e(TAG, "could not read $FILE_NAME; starting the counts over", it)
                emptyMap()
            }
    }

    /** The live view for the panel: what is on disk plus what has not been written yet. */
    @Synchronized
    fun read(context: Context): Map<String, Usage> = merged(stored(context), pending.toMap())

    /**
     * Writes at most once every half minute, on a thread nobody is typing on.
     *
     * The design said "when the input finishes". That hook is `LatinIME.onFinishInput`, an upstream
     * file, and the same design promised to touch none -- so this coalesces on a timer instead. The
     * cost is at most one lost sort order if the process dies, which is the cheapest thing in this
     * feature, and the file is a map of triggers to two numbers, so a write is nothing.
     */
    @Synchronized
    fun flushIfDue(context: Context, now: Long = System.currentTimeMillis()) {
        if (pending.isEmpty() || now - lastWriteAt < FLUSH_INTERVAL_MS) return
        lastWriteAt = now
        val app = context.applicationContext
        writer.execute { flush(app) }
    }

    /** Writes the pending counts and clears them. Called when the input finishes. */
    @Synchronized
    fun flush(context: Context) {
        if (pending.isEmpty()) return
        val toWrite = merged(stored(context), pending.toMap())
        if (write(context, toWrite)) pending.clear()
    }

    @Synchronized
    fun rename(context: Context, from: String, to: String) {
        // The pending counts move too, or an expansion from a moment ago would be filed under a
        // trigger that no longer exists and would be dropped by the next flush.
        val movedPending = renamed(pending.toMap(), from, to)
        pending.clear()
        pending.putAll(movedPending)
        write(context, renamed(stored(context), from, to))
    }

    @Synchronized
    fun forget(context: Context, trigger: String) {
        pending.remove(key(trigger))
        write(context, without(stored(context), trigger))
    }

    private fun write(context: Context, usage: Map<String, Usage>): Boolean = runCatching {
        file(context).replaceText(json.encodeToString(usage))
        onDisk = usage
        true
    }.getOrElse {
        // A count that could not be written costs a sort order, nothing the user typed.
        Log.e(TAG, "could not write $FILE_NAME", it)
        false
    }

    private const val TAG = "SnippetUsage"
}
