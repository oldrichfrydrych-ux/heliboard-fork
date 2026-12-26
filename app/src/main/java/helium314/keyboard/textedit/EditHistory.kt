// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.textedit

/** What the last edits replaced, in memory only, so that each can be taken back in one step (T8). */
class EditHistory {

    data class Edit(val start: Int, val before: String, val after: String)

    private val edits = ArrayDeque<Edit>()

    val canUndo: Boolean get() = edits.isNotEmpty()

    fun add(start: Int, before: String, after: String) {
        if (edits.size == MOST_EDITS) edits.removeFirst()
        edits.addLast(Edit(start, before, after))
    }

    /**
     * The edit to take back, or null if its result is no longer in its place.
     *
     * In that case everything is forgotten: the older edits describe the same, now unknown, text.
     */
    fun takeUndo(textAt: (start: Int, end: Int) -> String?): Edit? {
        val last = edits.removeLastOrNull() ?: return null
        if (textAt(last.start, last.start + last.after.length) == last.after) return last
        forget()
        return null
    }

    fun forget() = edits.clear()

    private companion object {
        const val MOST_EDITS = 20
    }
}
