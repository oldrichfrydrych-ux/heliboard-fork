// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.swipe

import java.io.ByteArrayOutputStream

/**
 * Bytes shaped like the start of a `.dict` file, for the tests that care what a dictionary header
 * looks like rather than what is in it.
 *
 * The layout is the one `FormatSpec` documents: magic number (4 bytes), format version (2), option
 * flags (2), header size including all four of those (4), then the attribute block. Only the shape
 * is reproduced here -- [DictionaryStamp] hashes the header rather than decoding it, so the
 * attribute block can be opaque -- and the body is filler, because nothing may read it.
 */
internal fun dictionaryBytes(
    version: Int = 202,
    attributes: String = "version=54",
    body: Byte = 7,
): ByteArray {
    val attrs = attributes.toByteArray()
    val headerSize = 12 + attrs.size
    return ByteArrayOutputStream().apply {
        write(byteArrayOf(0x9B.toByte(), 0xC1.toByte(), 0x3A, 0xFE.toByte()))
        write(byteArrayOf((version shr 8).toByte(), version.toByte()))
        write(byteArrayOf(0, 0))
        write(byteArrayOf(
            (headerSize shr 24).toByte(), (headerSize shr 16).toByte(),
            (headerSize shr 8).toByte(), headerSize.toByte(),
        ))
        write(attrs)
        write(ByteArray(64) { body })
    }.toByteArray()
}
