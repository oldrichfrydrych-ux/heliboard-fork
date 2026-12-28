// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.backup

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * The folder Olda picked, seen through `DocumentsContract`.
 *
 * Not `DocumentFile`: `androidx.documentfile` is not a dependency of this project and the work rules
 * forbid adding one without asking. `DocumentsContract` is the framework underneath it and does
 * everything needed here — create a file in a tree, list the tree, delete by document id.
 */
object BackupFolder {

    /** Named so that sorting the names sorts by time, which is what makes pruning a `sorted()`. */
    private const val PREFIX = "tactus-backup-"
    private const val SUFFIX = ".zip"

    fun nameFor(at: Date): String =
        PREFIX + SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(at) + SUFFIX

    /** Whether this is a file this feature wrote, and so one it may delete. */
    fun isOurs(name: String) = name.startsWith(PREFIX) && name.endsWith(SUFFIX)

    /**
     * Which of [existing] to delete so that [keep] of ours remain.
     *
     * Pure, and tested, because it is the part that can throw away someone's files. Everything that
     * is not ours is invisible to it: the folder belongs to Olda and may hold anything, and a backup
     * feature that tidies up its neighbours is a bug with a very bad blast radius.
     */
    fun namesToDelete(existing: List<String>, keep: Int): List<String> =
        existing.filter { isOurs(it) }
            .sorted()
            .dropLast(keep.coerceAtLeast(0))

    /** The children of a picked tree, as (document id, display name). */
    fun children(resolver: ContentResolver, treeUri: Uri): List<Pair<String, String>> {
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(
            treeUri, DocumentsContract.getTreeDocumentId(treeUri)
        )
        val out = mutableListOf<Pair<String, String>>()
        resolver.query(
            childrenUri,
            arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            ),
            null, null, null,
        )?.use { cursor ->
            while (cursor.moveToNext()) out.add(cursor.getString(0) to cursor.getString(1))
        }
        return out
    }

    /** Creates a zip in the tree and returns its uri, or null when the provider refuses. */
    fun createZip(resolver: ContentResolver, treeUri: Uri, name: String): Uri? {
        val parent = DocumentsContract.buildDocumentUriUsingTree(
            treeUri, DocumentsContract.getTreeDocumentId(treeUri)
        )
        return DocumentsContract.createDocument(resolver, parent, "application/zip", name)
    }

    /**
     * Writes a file that was just created, and takes it away again if that fails.
     *
     * The provider creates the file before there is anything in it, so a failure leaves one that is
     * named like a backup and counts as one of the five. Pruning goes by name and would keep it, and
     * delete a good one to make room. A failing [discard] must not replace the reason: that is what
     * the settings screen shows.
     */
    fun fill(open: () -> OutputStream?, discard: () -> Unit, write: (OutputStream) -> Unit) {
        try {
            open()?.use(write) ?: throw IllegalStateException("could not open the backup file for writing")
        } catch (t: Throwable) {
            runCatching(discard).onFailure(t::addSuppressed)
            throw t
        }
    }

    fun delete(resolver: ContentResolver, treeUri: Uri, documentId: String) {
        val uri = DocumentsContract.buildDocumentUriUsingTree(treeUri, documentId)
        DocumentsContract.deleteDocument(resolver, uri)
    }
}
