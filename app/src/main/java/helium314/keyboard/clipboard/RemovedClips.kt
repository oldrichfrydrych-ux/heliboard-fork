// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.clipboard

import helium314.keyboard.latin.ClipboardHistoryEntry
import helium314.keyboard.latin.database.ClipboardDao
import java.io.File

/**
 * What was last removed from the clipboard history, while it can still be put back.
 *
 * It is out of the database at once, so nothing that was removed survives the process. Only the
 * file of a picture waits, and one that is left over is swept up when the history is next opened.
 */
object RemovedClips {
    /** Offers to put back that many clips. Null while nobody can, and then nothing is held. */
    var onHeld: ((Int) -> Unit)? = null

    private var dao: ClipboardDao? = null
    private var held = emptyList<ClipboardHistoryEntry>()

    fun hold(from: ClipboardDao, entries: List<ClipboardHistoryEntry>) {
        forget()
        dao = from
        held = entries
        onHeld?.invoke(entries.size) ?: forget()
    }

    fun putBack() {
        val dao = dao ?: return
        for (clip in held.asReversed()) {
            if (dao.getAll().any { it.text == clip.text && it.filename == clip.filename }) continue // copied again since
            if (clip.filename != null && !File(ClipboardDao.clipFilesDir, clip.filename).exists()) continue
            dao.insertNewEntry(clip.timeStamp, clip.isPinned, clip.text, clip.filename, clip.mimeTypes, null)
        }
        forget()
    }

    /** From here on it is gone for good. */
    fun forget() {
        val kept = dao?.getAll()?.mapNotNullTo(HashSet()) { it.filename }.orEmpty()
        held.mapNotNull { it.filename }.filterNot { it in kept }.forEach { File(ClipboardDao.clipFilesDir, it).delete() }
        held = emptyList()
        dao = null
    }
}
