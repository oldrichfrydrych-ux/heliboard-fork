// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.textedit

/** What may still follow the mark that ends a sentence. */
private const val CLOSING = "\"'“”’»«)]"

/**
 * The sentence of [text] that [cursor] is in, without the space around it. Behind the last one it is
 * the last one, which has just been written. Null when there is nothing but space.
 *
 * Read by hand and not with BreakIterator, which ends a Czech sentence after "31." and "např.".
 */
fun sentenceAt(text: String, cursor: Int): IntRange? {
    var start = 0
    var last: IntRange? = null
    while (start < text.length) {
        val end = sentenceEnd(text, start)
        trimmed(text, start, end)?.let {
            last = it
            // Right behind the end is still this one: the cursor stays there after the last letter.
            if (cursor <= it.last + 1) return it
        }
        start = end
    }
    return last
}

private fun sentenceEnd(text: String, from: Int): Int {
    var at = from
    while (at < text.length) {
        val c = text[at++]
        if (c == '\n') return at
        if (c != '.' && c != '!' && c != '?' && c != '…') continue
        var onlyDot = c == '.' && text.getOrNull(at - 2) != '.'
        while (at < text.length && text[at] in ".!?…") {
            onlyDot = false
            at++
        }
        while (at < text.length && text[at] in CLOSING) at++
        if (at == text.length) return at
        if (!text[at].isWhitespace()) continue // 3.30, www.example.com
        if (onlyDot) {
            // "31. 12." and "např. dort": what goes on in small letters or numbers has not ended.
            val next = text.substring(at).trimStart(' ', '\u00A0', '\t').firstOrNull()
            if (next != null && (next.isDigit() || next.isLowerCase())) continue
        }
        return at
    }
    return at
}

/** The word of [text] that [cursor] is in or at, or else the one before it. Null when there is none. */
fun wordAt(text: String, cursor: Int): IntRange? {
    var end = cursor
    while (end < text.length && !text[end].isWhitespace()) end++
    while (end > 0) {
        while (end > 0 && text[end - 1].isWhitespace()) end--
        var start = end
        while (start > 0 && !text[start - 1].isWhitespace()) start--
        val first = (start until end).firstOrNull { text[it].isLetterOrDigit() }
        if (first != null) return first..(first until end).last { text[it].isLetterOrDigit() }
        end = start
    }
    return null
}

private fun trimmed(text: String, start: Int, end: Int): IntRange? {
    val first = (start until end).firstOrNull { !text[it].isWhitespace() } ?: return null
    return first..(first until end).last { !text[it].isWhitespace() }
}
