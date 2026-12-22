// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.tools.dict

import java.text.Normalizer

/**
 * Counting words and adjacent pairs out of a Czech corpus, for the next-word dictionary.
 *
 * Plain Kotlin with no Android imports, so it runs without Robolectric. Only the final conversion
 * to a binary dictionary needs the app's own logging classes.
 *
 * Case is left exactly as the corpus wrote it here. Folding a sentence-initial capital needs to know
 * how often the word stood mid-sentence, which is a statistic over the whole corpus, so it is a
 * second pass ([foldSentenceInitialCase]) rather than something counting can decide a word at a time.
 */
object Counting {

    /** The token [tokenize] emits where the run of words breaks; never a dictionary word. */
    const val SENTENCE_BREAK = "."

    /**
     * Czech plus the rest of basic Latin. `q`, `w` and `x` are in because Czech borrows them, and a
     * token is kept only if *every* character is one of these -- digits, punctuation, emoji and
     * run-together subtitle noise all fail that, which is the point.
     */
    private const val CZECH_LETTERS = "aábcčdďeéěfghiíjklmnňoópqrřsštťuúůvwxyýzž"

    /**
     * `MAX_WORD_LENGTH` in the native code, and `DICTIONARY_MAX_WORD_LENGTH` in Java. Note that
     * `FusionDictionary.add` drops a word at `length >= this`, so 48 itself is too long: a token of
     * exactly 48 would be emitted, never added, and leave a `bigram=` pointing at no `word=` node.
     */
    const val MAX_WORD_LENGTH = 48

    /**
     * Punctuation that can stand alone between two words without separating them. Subtitles are
     * written with detached dashes for a change of speaker and with spaced-out commas and quotes;
     * none of that means the surrounding words were not spoken in sequence.
     */
    private const val DETACHED_PUNCTUATION = "-\u2013\u2014'\"\u201e\u201c\u201d\u2018\u2019" +
        "\u00ab\u00bb()[]{}\u2026,;:\u00a1\u00bf*\u2022"

    private val letters: Set<Char> =
        (CZECH_LETTERS + CZECH_LETTERS.uppercase()).toSet()

    private fun isWordChar(c: Char) = c in letters

    /**
     * Splits [line] into words and [SENTENCE_BREAK] markers.
     *
     * A break is emitted where a sentence ends and also where a token was thrown away, because noise
     * interrupts the run of words just as a full stop does: the words on either side of a URL were
     * never adjacent. Leading and trailing non-letters are trimmed, so `"Ahoj."` is a word and a
     * break, and a subtitle's standalone dash is neither.
     */
    fun tokenize(line: String): List<String> {
        val out = ArrayList<String>()
        for (raw in line.split(' ', '\t', '\u00a0')) {
            if (raw.isEmpty()) continue
            val lead = raw.takeWhile { !isWordChar(it) }
            val core = raw.drop(lead.length).dropLastWhile { !isWordChar(it) }
            val trail = raw.drop(lead.length + core.length)
            val breaks = (lead + trail).any { it == '.' || it == '!' || it == '?' }
            if (core.isEmpty()) {
                // Nothing here was a word. Detached speech punctuation does not interrupt the run --
                // the words on either side of a dash or a stray comma really were adjacent. Anything
                // else standing on its own is content: a number, a timecode, a note glyph. Those
                // separate words that were never spoken next to each other.
                if (breaks || raw.any { it !in DETACHED_PUNCTUATION }) out.add(SENTENCE_BREAK)
                continue
            }
            if (core.all { isWordChar(it) } && core.codePointCount(0, core.length) < MAX_WORD_LENGTH) {
                out.add(core)
            } else {
                out.add(SENTENCE_BREAK)
            }
            if (breaks) out.add(SENTENCE_BREAK)
        }
        return out
    }

    /**
     * Counts unigrams, adjacent pairs and sentence-initial occurrences, then drops everything seen
     * fewer than [minCount] times.
     *
     * Pruning happens once, at the end, so the result does not depend on the order the lines
     * arrived in. For a corpus too large to hold, the caller counts one file at a time and merges —
     * which loses words that sit just under the threshold in every file separately, an
     * approximation a frequency table can afford.
     */
    fun count(lines: Sequence<String>, minCount: Long): Counts {
        val unigrams = HashMap<String, Long>()
        val bigrams = HashMap<String, HashMap<String, Long>>()
        val sentenceInitial = HashMap<String, Long>()
        for (line in lines) {
            var previous: String? = null
            var atSentenceStart = true
            for (token in tokenize(line)) {
                if (token == SENTENCE_BREAK) {
                    previous = null
                    atSentenceStart = true
                    continue
                }
                unigrams.merge(token, 1L, Long::plus)
                if (atSentenceStart) sentenceInitial.merge(token, 1L, Long::plus)
                previous?.let { bigrams.getOrPut(it) { HashMap() }.merge(token, 1L, Long::plus) }
                previous = token
                atSentenceStart = false
            }
        }
        val kept = unigrams.filterValues { it >= minCount }
        return Counts(
            unigrams = kept,
            bigrams = bigrams.filterKeys { it in kept }
                .mapValues { (_, successors) ->
                    successors.filter { (word, n) -> word in kept && n >= minCount }
                }
                .filterValues { it.isNotEmpty() },
            sentenceInitial = sentenceInitial.filterKeys { it in kept },
        )
    }

    /**
     * Drops a word written without its diacritics when a more frequent accented form of it exists.
     *
     * Subtitles are full of Czech typed without diacritics, and such a word must never reach the
     * dictionary: a word the keyboard believes in is a word it stops correcting, which would break
     * the autocorrect that puts the accents back. Accent stripping is only ever used to *find* these
     * — never to write a key.
     */
    fun dropAccentStrippedVariants(counts: Counts): Counts {
        val byStripped = counts.unigrams.keys.groupBy { stripAccents(it) }
        val doomed = counts.unigrams.keys.filter { word ->
            stripAccents(word) == word &&
                byStripped[word].orEmpty().any { other ->
                    other != word && counts.unigrams.getValue(other) > counts.unigrams.getValue(word)
                }
        }.toSet()
        return counts.without(doomed)
    }

    /**
     * Folds a capitalised word into its lower-case form unless it is a name.
     *
     * A word is taken for a name when more than [properNounRatio] of its occurrences stood
     * mid-sentence, where a capital was a choice rather than a convention.
     */
    fun foldSentenceInitialCase(counts: Counts, properNounRatio: Double): Counts {
        val folds = counts.unigrams.keys.mapNotNull { word ->
            val lower = word.lowercase()
            if (lower == word) return@mapNotNull null
            val total = counts.unigrams.getValue(word)
            val midSentence = total - (counts.sentenceInitial[word] ?: 0L)
            if (midSentence.toDouble() / total > properNounRatio) null else word to lower
        }.toMap()
        if (folds.isEmpty()) return counts
        return counts.renamed(folds)
    }

    private fun stripAccents(word: String): String =
        Normalizer.normalize(word, Normalizer.Form.NFD)
            .filter { Character.getType(it) != Character.NON_SPACING_MARK.toInt() }

    private fun Counts.without(doomed: Set<String>) = Counts(
        unigrams = unigrams.filterKeys { it !in doomed },
        bigrams = bigrams.filterKeys { it !in doomed }
            .mapValues { (_, successors) -> successors.filterKeys { it !in doomed } }
            .filterValues { it.isNotEmpty() },
        sentenceInitial = sentenceInitial.filterKeys { it !in doomed },
    )

    /** Renames words, merging counts where the new name already exists, on both sides of a bigram. */
    private fun Counts.renamed(renames: Map<String, String>): Counts {
        fun name(word: String) = renames[word] ?: word
        val unigrams = HashMap<String, Long>()
        this.unigrams.forEach { (word, n) -> unigrams.merge(name(word), n, Long::plus) }
        val sentenceInitial = HashMap<String, Long>()
        this.sentenceInitial.forEach { (word, n) -> sentenceInitial.merge(name(word), n, Long::plus) }
        val bigrams = HashMap<String, HashMap<String, Long>>()
        this.bigrams.forEach { (first, successors) ->
            val target = bigrams.getOrPut(name(first)) { HashMap() }
            successors.forEach { (second, n) -> target.merge(name(second), n, Long::plus) }
        }
        return Counts(unigrams, bigrams, sentenceInitial)
    }
}

/**
 * What a corpus pass produced.
 *
 * [sentenceInitial] is how many of a word's occurrences stood at the start of a sentence, which
 * [Counting.foldSentenceInitialCase] needs and cannot recover from the other two maps once counting
 * is over.
 */
data class Counts(
    val unigrams: Map<String, Long>,
    val bigrams: Map<String, Map<String, Long>>,
    val sentenceInitial: Map<String, Long> = emptyMap(),
)
