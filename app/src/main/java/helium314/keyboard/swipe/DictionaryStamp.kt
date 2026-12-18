// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.swipe

import helium314.keyboard.latin.makedict.FormatSpec
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.security.MessageDigest

/**
 * A short, stable name for what is *inside* a dictionary file.
 *
 * The swipe index is tagged with a fingerprint of the dictionaries it was built from, so that an
 * index never outlives them. The fingerprint used to include each file's modification time, which
 * is a property of the copy on disk and not of the dictionary: installing a build re-extracts every
 * bundled `.dict` from the APK, writing identical bytes under a new timestamp. Every install
 * therefore looked like a dictionary change, the cached index was refused, and the keyboard spent
 * minutes rebuilding a vocabulary that had not moved.
 *
 * What travels with the contents is the header. `FormatSpec` lays it out as the magic number, the
 * format version, option flags, the header's own length, and then the attribute block holding the
 * dictionary's locale, id, version and date. Hashing those bytes gives a value that is identical
 * for two copies of the same dictionary and different for two releases of it.
 *
 * **Why not `DictionaryInfoUtils.getDictionaryFileHeaderOrNull`.** That opens the file through
 * `BinaryDictionary`, which means the native library -- so it cannot run in a unit test, and it
 * maps and parses a multi-megabyte dictionary to answer a question the first few hundred bytes
 * already settle. This reads the header block and nothing else.
 */
internal object DictionaryStamp {

    /** Magic number, format version, option flags, header length: the part at a known offset. */
    private const val FIXED_HEADER = 12

    /**
     * A header longer than this is not one.
     *
     * The length is read from the file, so a corrupt or hostile one could otherwise ask for an
     * allocation the size of the file. Real headers are a few hundred bytes.
     */
    private const val MAX_HEADER = 64 * 1024

    /**
     * The stamp for [file], or null when it does not begin like a dictionary.
     *
     * Null is an answer, not a failure: the stamp is computed over whatever happens to be in the
     * cache directories, and one unreadable file there must not stop the keyboard fingerprinting
     * the rest. The caller falls back to the file's name and length.
     */
    fun of(file: File): String? = try {
        RandomAccessFile(file, "r").use { handle ->
            val length = handle.length()
            if (length < FIXED_HEADER) return null
            val fixed = ByteArray(FIXED_HEADER)
            handle.readFully(fixed)
            val fields = ByteBuffer.wrap(fixed) // big-endian, as the format is
            if (fields.int != FormatSpec.MAGIC_NUMBER) return null
            fields.short // format version, hashed below rather than read here
            fields.short // option flags, likewise
            val headerSize = fields.int
            if (headerSize < FIXED_HEADER || headerSize > MAX_HEADER || headerSize > length) return null
            val header = ByteArray(headerSize)
            handle.seek(0)
            handle.readFully(header)
            MessageDigest.getInstance("SHA-256").digest(header).joinToString("") { "%02x".format(it) }
        }
    } catch (_: IOException) {
        null
    }
}
