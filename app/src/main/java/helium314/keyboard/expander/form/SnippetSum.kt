// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.expander.form

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode

/**
 * Works out `{calc:Počet*Cena}`: the four operations, brackets, numbers and field labels.
 *
 * Deliberately nothing more. There are no functions, conditions or names of one's own, so a snippet
 * stays a text with a sum in it and never becomes a program.
 *
 * Read by hand, one character at a time, for the reason [SnippetFormParser] gives, and digits are
 * `0` to `9` and nothing else: what counts as a digit is the other thing on which Android and the
 * test machine can disagree. Counted in decimal, so 0,1 + 0,2 is 0,3.
 */
object SnippetSum {
    sealed interface Result {
        /** The finished text, with a decimal comma. */
        data class Value(val text: String) : Result

        /** The field labelled [label] holds something that is not a number. */
        data class NotANumber(val label: String) : Result

        /** The sum names [label], and no field is called that. */
        data class UnknownLabel(val label: String) : Result

        /** The sum cannot be read, or it divides by zero. */
        data object Broken : Result
    }

    private const val DEFAULT_DECIMALS = 2

    /** Far more than anyone nests, and far less than what would exhaust the stack. */
    private const val MAX_DEPTH = 32

    /** A longer row of digits is not an amount, and arithmetic on it would be slow while typing. */
    private const val MAX_NUMBER_LENGTH = 30

    /**
     * The result of [text], with exactly [decimals] places, or with at most two when that is null.
     *
     * [answerOf] gives what the user typed into the field with a given label, null for no such
     * field. A sum that cannot be read is [Result.Broken] whatever its fields hold: asking for a
     * number that would not help is worse than leaving the placeholder visible.
     */
    fun work(text: String, decimals: Int?, answerOf: (String) -> String?): Result {
        val reader = Reader(text, answerOf)
        val value = reader.whole() ?: return Result.Broken
        reader.unknown?.let { return Result.UnknownLabel(it) }
        reader.notANumber?.let { return Result.NotANumber(it) }
        return Result.Value(written(value, decimals))
    }

    private fun written(value: BigDecimal, decimals: Int?): String {
        val rounded = value.setScale(decimals ?: DEFAULT_DECIMALS, RoundingMode.HALF_UP)
        val shown = if (decimals == null) rounded.stripTrailingZeros() else rounded
        return shown.toPlainString().replace('.', ',')
    }

    /**
     * [text] as a number, or null: digits with an optional decimal comma or point, and optionally
     * spaces between thousands.
     */
    private fun number(text: String): BigDecimal? {
        val trimmed = text.trim { it.isSpace() }
        if (trimmed.length > MAX_NUMBER_LENGTH) return null
        val at = trimmed.indexOfFirst { it == ',' || it == '.' }
        val whole = if (at < 0) trimmed else trimmed.substring(0, at)
        val fraction = if (at < 0) null else trimmed.substring(at + 1)
        val groups = whole.split(' ', '\u00A0', '\u202F')
        if (groups.any { !it.isDigits() } || fraction?.isDigits() == false) return null
        if (groups.size > 1 && (groups[0].length > 3 || groups.drop(1).any { it.length != 3 })) return null
        return BigDecimal(groups.joinToString("") + if (fraction == null) "" else ".$fraction")
    }

    /** What a person typed, which unlike a number in a sum can carry its own sign. */
    private fun answer(text: String): BigDecimal? {
        val trimmed = text.trim { it.isSpace() }
        return when (trimmed.firstOrNull()) {
            '-' -> number(trimmed.drop(1))?.negate()
            '+' -> number(trimmed.drop(1))
            else -> number(trimmed)
        }
    }

    private fun Char.isSpace() = this == ' ' || this == '\u00A0' || this == '\u202F'
    private fun Char.isNumeral() = this in '0'..'9'
    private fun String.isDigits() = isNotEmpty() && all { it.isNumeral() }

    /** Every function returns null for a sum that cannot be read, and that null goes to the top. */
    private class Reader(private val text: String, private val answerOf: (String) -> String?) {
        var unknown: String? = null
            private set
        var notANumber: String? = null
            private set
        private var at = 0
        private var depth = 0

        private fun peek(): Char? {
            while (at < text.length && text[at].isSpace()) at++
            return text.getOrNull(at)
        }

        fun whole(): BigDecimal? = sum()?.takeIf { peek() == null }

        private fun sum(): BigDecimal? {
            var value = product() ?: return null
            while (true) {
                val sign = peek()
                if (sign != '+' && sign != '-') return value
                at++
                val next = product() ?: return null
                value = if (sign == '+') value.add(next, MathContext.DECIMAL128)
                else value.subtract(next, MathContext.DECIMAL128)
            }
        }

        private fun product(): BigDecimal? {
            var value = factor() ?: return null
            while (true) {
                val sign = peek()
                if (sign != '*' && sign != '/') return value
                at++
                val next = factor() ?: return null
                value = when {
                    sign == '*' -> value.multiply(next, MathContext.DECIMAL128)
                    next.signum() != 0 -> value.divide(next, MathContext.DECIMAL128)
                    // A field without a number stands in as 1, so this zero may not be a real one.
                    unknown != null || notANumber != null -> BigDecimal.ONE
                    else -> return null
                }
            }
        }

        private fun factor(): BigDecimal? {
            val negative = peek() == '-'
            if (negative) at++
            val first = peek() ?: return null
            val value = when {
                first == '(' -> bracket()
                first.isNumeral() -> number(run { it.isNumeral() || it.isSpace() || it == ',' || it == '.' })
                first.isLetter() -> field(run { it.isLetter() || it.isNumeral() || it.isSpace() })
                else -> null
            } ?: return null
            return if (negative) value.negate() else value
        }

        private fun bracket(): BigDecimal? {
            if (++depth > MAX_DEPTH) return null
            at++
            val value = sum() ?: return null
            if (peek() != ')') return null
            at++
            depth--
            return value
        }

        private fun run(belongs: (Char) -> Boolean): String {
            val start = at
            while (at < text.length && belongs(text[at])) at++
            return text.substring(start, at).trim { it.isSpace() }
        }

        private fun field(label: String): BigDecimal {
            val typed = answerOf(label)
            if (typed == null) {
                if (unknown == null) unknown = label
                return BigDecimal.ONE
            }
            return answer(typed) ?: BigDecimal.ONE.also { if (notANumber == null) notANumber = label }
        }
    }
}
