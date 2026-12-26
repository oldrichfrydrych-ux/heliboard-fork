// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.clipboard

import kotlin.math.max

/** A part of a clip that is worth pasting on its own. [text] is what gets pasted. */
data class ClipPart(val kind: Kind, val text: String) {
    /** In the order in which they are offered. */
    enum class Kind { CODE, IBAN, LINK, EMAIL, PHONE }
}

/**
 * The parts of [text] to offer: at most [MAX_PARTS], one of a kind (T5).
 *
 * Read from the clip each time and never stored or logged. A wrong button costs more than a missing
 * one, so anything ambiguous is left out: a number is a code only near a word that says so.
 */
fun findClipParts(text: String): List<ClipPart> {
    val read = text.take(READ_CHARS)
    val isCut = read.length < text.length
    val taken = mutableListOf<IntRange>() // no character belongs to two parts
    val found = mutableListOf<ClipPart>()

    fun isFree(range: IntRange) = taken.none { it.first <= range.last && range.first <= it.last }
    fun add(kind: ClipPart.Kind, range: IntRange, part: String = read.substring(range)) {
        if (!isFree(range)) return
        taken += range
        // what touches the cut may continue behind it
        if (isCut && range.last >= read.trimEnd().lastIndex) return
        if (found.none { it.kind == kind }) found += ClipPart(kind, part)
    }

    LINK.findAll(read).forEach { add(ClipPart.Kind.LINK, it.range.first..<it.range.first + linkLength(it.value)) }
    EMAIL.findAll(read).forEach { add(ClipPart.Kind.EMAIL, it.range) }
    var ibanLike = IBAN_LIKE.find(read)
    while (ibanLike != null) {
        val iban = ibanAt(read, ibanLike.range.first)
        if (iban != null) add(ClipPart.Kind.IBAN, iban, read.substring(iban).filterNot { it.isWhitespace() })
        else taken += ibanLike.range // a mistyped account number is not a code or a phone either
        ibanLike = IBAN_LIKE.find(read, (iban ?: ibanLike.range).last + 1)
    }
    PHONE.findAll(read).forEach { add(ClipPart.Kind.PHONE, it.range) }
    val codeWords = CODE_WORD.findAll(read).map { it.range }.filter(::isFree).toList()
    CODE.findAll(read).map { it.range }.filter(::isFree)
        .mapNotNull { code -> codeWords.minOfOrNull { distance(it, code) }?.let { code to it } }
        .filter { it.second <= CODE_WORD_DISTANCE }
        .minByOrNull { it.second }
        ?.let { add(ClipPart.Kind.CODE, it.first) }

    // tapping the clip already pastes that
    val whole = text.trim().takeIf { it.length <= READ_CHARS }?.filterNot { it.isWhitespace() }
    return found.filter { it.text.filterNot { c -> c.isWhitespace() } != whole }.sortedBy { it.kind }.take(MAX_PARTS)
}

private const val MAX_PARTS = 3
private const val READ_CHARS = 1000
private const val CODE_WORD_DISTANCE = 40

private const val SPACE = "[ \\u00A0\\u202F]"
private const val NOT_AFTER_WORD = "(?<![\\p{L}\\p{N}])"
private const val NOT_IN_PRICE = "(?!$SPACE?(?:Kč|CZK|EUR|USD|€|\\$|,-))"

private val LINK = Regex("(?i)(?<![\\p{L}\\p{N}@])(?:https?://|www\\.)[\\p{L}\\p{N}\\[][^\\s<>\"„“”]*")
private val EMAIL = Regex(
    "(?<![\\p{L}\\p{N}._%+-])[\\p{L}\\p{N}][\\p{L}\\p{N}._%+-]{0,63}@(?:[\\p{L}\\p{N}-]+\\.)+\\p{L}{2,}")
private val IBAN_LIKE = Regex("$NOT_AFTER_WORD[A-Z]{2}\\d{2}(?:$SPACE?[A-Z0-9]){11,30}")
private val PHONE = Regex(
    "(?<![\\p{L}\\p{N}+])(?:" +
        "(?:\\+|00)42[01](?:$SPACE?\\d{3}){3}(?!\\d)" +
        "|(?:\\+|00)(?!42[01])[1-9]\\d{0,2}(?:[ \\u00A0-]?\\d{2,}){2,6}(?!\\d)" +
        // nine digits are a phone only in the usual grouping, else they may be any number
        "|(?<!\\d$SPACE)(?<![€$])[2-9]\\d{2}$SPACE\\d{3}$SPACE\\d{3}(?!$SPACE?\\d|[.,]\\d|\\p{L})$NOT_IN_PRICE" +
        ")")
private val CODE = Regex( // the lookarounds keep out dates, times, decimals and prices
    "$NOT_AFTER_WORD(?<!\\d[.,:/-])(?<!\\d\\.$SPACE)(?<![€$])" +
        "(?:\\d{4,8}|(?=[A-Z]*\\d)(?=\\d*[A-Z])[A-Z0-9]{4,8})" +
        "(?![\\p{L}\\p{N}]|[.,:/-]\\d)$NOT_IN_PRICE")
private val CODE_WORD = Regex( // \p{M}: an accent may be a character of its own
    "(?i)$NOT_AFTER_WORD(?:k[oó]\\p{M}*d(?:em|u|y)?|(?:pass)?code|pin|otp|verification" +
        "|ov[eě]\\p{M}*[rř]\\p{M}*(?:en|ov)\\p{L}*)(?![\\p{L}\\p{N}\\p{M}])")

private fun distance(a: IntRange, b: IntRange) = max(b.first - a.last, a.first - b.last)

/** Without the punctuation of the sentence around it, but with a bracket that the link itself opened. */
private fun linkLength(link: String): Int {
    var end = link.length
    while (end > 0) {
        val last = link[end - 1]
        val isOutside = last in ".,;:!?'…»*" ||
            last == ')' && link.take(end).let { l -> l.count { it == ')' } > l.count { it == '(' } }
        if (!isOutside) break
        end--
    }
    return end
}

/** Where the IBAN that starts at [start] lies, if its country, length and check digits are right. */
private fun ibanAt(text: String, start: Int): IntRange? {
    val length = IBAN_LENGTHS[text.substring(start, start + 2)] ?: return null
    val iban = StringBuilder()
    var end = start
    while (iban.length < length) {
        val char = text.getOrNull(end++) ?: return null
        if (char in 'A'..'Z' || char in '0'..'9') iban.append(char)
        else if (!char.isWhitespace()) return null
    }
    if (text.getOrNull(end)?.isLetterOrDigit() == true) return null
    val remainder = (iban.drop(4).toString() + iban.take(4)).fold(0) { rest, char ->
        val value = Character.getNumericValue(char) // A is 10, Z is 35
        (rest * (if (value > 9) 100 else 10) + value) % 97
    }
    return if (remainder == 1) start..<end else null
}

/** Lengths from the SWIFT IBAN registry. */
private val IBAN_LENGTHS = ("AD24 AE23 AL28 AT20 AZ28 BA20 BE16 BG22 BH22 BR29 BY28 CH21 CR22 CY28 CZ24 DE22 DK18 " +
    "DO28 EE20 EG29 ES24 FI18 FO18 FR27 GB22 GE22 GI23 GL18 GR27 GT28 HR21 HU28 IE22 IL23 IS26 IT27 JO30 KW30 " +
    "KZ20 LB28 LI21 LT20 LU20 LV21 MC27 MD24 ME22 MK19 MR27 MT31 MU30 NL18 NO15 PK24 PL28 PS29 PT25 QA29 RO24 " +
    "RS22 SA24 SE24 SI19 SK24 SM27 TN24 TR26 UA29 VA22 VG24 XK20")
    .split(' ').associate { it.take(2) to it.drop(2).toInt() }
