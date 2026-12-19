// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.expander.io

import helium314.keyboard.expander.ExpanderEngine
import helium314.keyboard.expander.Snippet
import helium314.keyboard.expander.TriggerMode

/** Why a record in an imported file did not become a snippet. */
enum class SkipReason {
    /** Its trigger is already held — by a stored snippet, or by one this same import added. */
    DUPLICATE_TRIGGER,

    /** It has no trigger to type. */
    BLANK_TRIGGER,

    /** It has a trigger but nothing to expand to. */
    BLANK_EXPANSION,
}

/**
 * One line of the import report.
 *
 * [label] is what the report calls the record by: its trimmed trigger, or — when the record has
 * none — the start of its text, so that a nameless record is still recognisable in the file the
 * person is about to go and fix. [heldBy] is the expansion of the snippet already holding the
 * trigger, and is empty for every other reason.
 */
data class Skipped(val label: String, val reason: SkipReason, val heldBy: String = "")

/**
 * What an import would do: [added] is written, [skipped] is reported.
 *
 * [demoted] holds the triggers of snippets in [added] whose immediate mode was lowered to
 * [TriggerMode.ON_DELIMITER] because, among the snippets that will exist after this import, it
 * could never have fired. They are reported too: a snippet that silently does nothing for ever is
 * the failure the mode rule exists to prevent, and the editor refuses such a trigger outright.
 */
data class ImportResult(
    val added: List<Snippet>,
    val skipped: List<Skipped>,
    val demoted: List<String> = emptyList(),
)

/**
 * Deciding what an imported file may add, and saying what it may not.
 *
 * A trigger that is already taken is **never** overwritten — snippets are the user's own writing
 * and the store is their only copy, so an import that silently replaced one would be destroying
 * data to save the user a dialog. The rule is [ExpanderEngine.duplicateTriggerIn], the same one the
 * snippet editor refuses on, so there is one definition of a duplicate and not two.
 *
 * Nothing here touches storage: a caller decides the whole outcome before writing anything, which
 * is what keeps an import from half-finishing.
 */
object SnippetImport {
    /** How much of a triggerless record's text stands in for its name in the report. */
    private const val LABEL_LENGTH = 20

    fun merge(existing: List<Snippet>, incoming: List<Snippet>): ImportResult {
        // What a trigger is judged against: the store plus what this import has already added, so
        // two records in one file carrying the same trigger do not both land.
        val taken = existing.toMutableList()
        val added = mutableListOf<Snippet>()
        val skipped = mutableListOf<Skipped>()
        for (record in incoming) {
            val trigger = record.trigger.trim()
            when {
                trigger.isEmpty() ->
                    skipped += Skipped(labelFor(record), SkipReason.BLANK_TRIGGER)
                record.expansion.isBlank() ->
                    skipped += Skipped(trigger, SkipReason.BLANK_EXPANSION)
                else -> {
                    val holder = ExpanderEngine.duplicateTriggerIn(trigger, taken)
                    if (holder != null) {
                        skipped += Skipped(trigger, SkipReason.DUPLICATE_TRIGGER, shorten(holder.expansion))
                    } else {
                        val snippet = record.copy(trigger = trigger)
                        added += snippet
                        taken += snippet
                    }
                }
            }
        }
        // An immediate trigger is judged against everything that will exist once this import lands,
        // which is only known now: a file can carry `;a` and `;ab` in either order, and whichever
        // came first would otherwise have been waved through against a store that lacked the other.
        val demoted = mutableListOf<String>()
        val settled = added.map { snippet ->
            if (snippet.mode != TriggerMode.IMMEDIATE) return@map snippet
            val others = taken.filter { it !== snippet }
            if (ExpanderEngine.immediateRefusalFor(snippet.trigger, others) == null) {
                snippet
            } else {
                demoted += snippet.trigger
                snippet.copy(mode = TriggerMode.ON_DELIMITER)
            }
        }
        return ImportResult(settled, skipped, demoted)
    }

    private fun labelFor(record: Snippet): String =
        shorten(record.expansion).ifEmpty { "…" }

    /** One line's worth of a snippet's text. The report is one record per line and expansions are
     *  often several lines long -- a signature, most of all -- so they are flattened here rather
     *  than left to turn the report into a wall of text. */
    private fun shorten(text: String): String =
        text.replace('\n', ' ').replace('\r', ' ').trim().take(LABEL_LENGTH)
}
