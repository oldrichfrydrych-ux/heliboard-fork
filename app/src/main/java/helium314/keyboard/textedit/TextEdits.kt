// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.textedit

import java.text.Normalizer

/**
 * [text] without the marks on Latin, Greek and Cyrillic letters.
 *
 * Only a mark that stands on such a letter goes: in other scripts the same step would take vowels
 * away. What has no such mark is returned untouched, not even recomposed.
 */
fun withoutAccents(text: String): String {
    val decomposed = Normalizer.normalize(text, Normalizer.Form.NFD)
    if (!ACCENTED.containsMatchIn(decomposed)) return text
    return Normalizer.normalize(decomposed.replace(ACCENTED, "$1"), Normalizer.Form.NFC)
}

/** [text] with single spaces, no spaces around line breaks and at most one blank line in a row. */
fun withTidySpaces(text: String): String = text
    .replace(INVISIBLE, "")
    .replace(LINE_BREAK, "\n")
    .replace(BLANKS, " ")
    .replace(BLANK_AROUND_BREAK, "\n")
    .replace(BLANK_LINES, "\n\n")

private val ACCENTED = Regex("([\\p{IsLatin}\\p{IsGreek}\\p{IsCyrillic}])[\\u0300-\\u036F]+")

// U+200C and U+200D are left alone: they hold emoji together and shape letters in some scripts.
private val INVISIBLE = Regex("[\\u200B\\u2060\\uFEFF]")
private val LINE_BREAK = Regex("\\r\\n?")
private val BLANKS = Regex("[\\p{Zs}\\t]+")
private val BLANK_AROUND_BREAK = Regex(" ?\\n ?")
private val BLANK_LINES = Regex("\\n{3,}")
