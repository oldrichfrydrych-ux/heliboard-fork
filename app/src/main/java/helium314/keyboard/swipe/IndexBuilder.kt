// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.swipe

import com.android.inputmethod.latin.BinaryDictionary
import helium314.keyboard.latin.common.LocaleUtils.constructLocale
import helium314.keyboard.latin.dictionary.DictionaryInfoUtils

import helium314.keyboard.latin.utils.ScriptUtils
import java.io.File
import java.io.IOException
import java.util.PriorityQueue

/**
 * Builds the decoder's vocabulary out of the dictionaries the user already has.
 *
 * Three jobs, each there for a reason the review made concrete. The **cap** keeps a million-word
 * dictionary inside the engine's memory budget, and it is enforced *while walking* — an unbounded
 * list of every word, sorted afterwards, peaked at tens of megabytes. The **rank normalisation**
 * makes Czech and English comparable, because a `WordProperty`'s probability is normalised only
 * within its own dictionary. And the **filter** keeps out what upstream's own word-list walk keeps
 * out, including offensive words when the user has asked for those to be blocked.
 */
object IndexBuilder {
    private const val TAG = "SwipeIndexBuilder"

    /** How many words are kept per dictionary. A starting value; the baseline measurement against
     *  the 30 MB budget is what makes it answerable. */
    /**
     * How many of a dictionary's most probable words the index keeps.
     *
     * **Measured on the phone**, with a real 150 000-word Czech index and a real prior, replaying
     * 850 recorded gestures. Recall and latency both rise with the cap, so this is the whole
     * trade-off in one number:
     *
     * | cap | top-1 | top-3 | decode median | p95 |
     * |---|---|---|---|---|
     * | 25 000 | 0.348 | 0.429 | 2.5 ms | 9.6 ms |
     * | 50 000 | 0.454 | 0.567 | 4.7 ms | 18.6 ms |
     * | **100 000** | **0.557** | **0.719** | **9.3 ms** | **39.5 ms** |
     * | 150 000 | 0.600 | 0.782 | 13.8 ms | 56.3 ms |
     *
     * **That table is stale in both columns, and it is kept because it is why this was 100 000.**
     * Its latency said 100 000 was the largest cap fitting the spec's 50 ms p95 budget, with
     * 150 000 missing it at 56 ms. It also predates [BEST_FIRST], so its recall figures were
     * measured while ties were broken by heap layout and are not reproducible from this code.
     *
     * **Re-measured on the phone on 2026-12-20**, after the scorer's rewrite dropped roughly a
     * quarter of a million allocations per decode, over 850 recorded gestures against an index
     * built from `cs/main_user.dict` and `en-US/main.dict`:
     *
     * | cap | top-1 | top-3 | decode p95 | worst |
     * |---|---|---|---|---|
     * | 100 000 | 0.4412 | 0.5824 | 3.5 ms | 16.8 ms |
     * | 150 000 | 0.4847 | 0.6553 | 5.6 ms | 25.8 ms |
     * | **300 000** | **0.5129** | **0.7094** | **12.7 ms** | **32.2 ms** |
     *
     * The budget that bought 100 000 is gone: 150 000 costs 5.6 ms at the p95 where it once cost
     * 56. 300 000 is a quarter of the budget and buys 7.2 points of top-1 over the old cap. It is
     * also where the vocabulary runs out — the two dictionaries offer 306 085 indexable words
     * between them — so there is no next step worth taking. The figures are at the weights shipped
     * before `ScoreWeights`' own re-sweep; both changes together are in
     * `docs/superpowers/notes/2026-12-20-real-index-weight-sweep.md`.
     *
     * **It does not bound build time.** Walking the dictionary visits every word whatever the cap;
     * on this phone that is 275 seconds for one 15 MB dictionary, which is why the walk now runs in
     * a foreground service. The two dictionaries actually installed take 4.3 seconds between them,
     * unchanged by tripling the cap.
     */
    const val DEFAULT_CAP = 300_000

    /** Rarer than this and the dictionary's own tail is mostly noise — upstream's walk uses the
     *  same floor, with the same comment about unknown and rare words. */
    private const val MIN_PROBABILITY = 2

    /**
     * The order the cap is applied in: most probable first, ties broken **by the word's hash**.
     *
     * The tie-break is not cosmetic. The Czech dictionary carries about 253 distinct probability
     * values across 3.15 million words, so the cut at [DEFAULT_CAP] is almost entirely ties — and
     * comparing on probability alone left which of them survived to `PriorityQueue`'s internal
     * layout. Two builds of one dictionary could keep different vocabularies, which makes a
     * measured recall figure unreproducible and "the index" an ambiguous thing to talk about.
     *
     * **Not by the word, and not by its raw hash.** Comparing strings orders by UTF-16 code unit,
     * and every Czech diacritic sits above `z` — á, č, ě, í, ř, š, ť, ů, ž. Since the cut is almost
     * all ties, ordering by the word evicts every accented word at the boundary probability, in a
     * vocabulary built mainly for Czech: reproducible and wrong, where the old heap order was at
     * least even-handed. `String.hashCode` does not help, which is worth writing down because it
     * looks like it should: it is `c₀·31ⁿ⁻¹ + c₁·31ⁿ⁻² + …`, so for words of equal length it
     * preserves first-character order exactly — `"ž00"` hashes to 368 638 while every `"a.."` word
     * of that length lands below 95 000.
     *
     * So the hash goes through [scramble] first. The word itself is the last resort, for scramble
     * collisions only, where the bias it reintroduces is confined to a handful of words.
     */
    internal val BEST_FIRST: Comparator<Pair<String, Int>> =
        compareByDescending<Pair<String, Int>> { it.second }
            .thenBy { scramble(it.first) }
            .thenBy { it.first }

    /**
     * A word's hash with its bits mixed, so that ordering by it is reproducible without being
     * correlated with the alphabet.
     *
     * MurmurHash3's finalizer: two xor-shifts and two odd multiplications, which is enough
     * avalanche that changing the first letter moves the whole value rather than shifting it in one
     * direction. Every operation is specified — `String.hashCode` by the language specification,
     * `Int` arithmetic as two's-complement wraparound — so the same word scrambles to the same
     * number on every device and every version, which is what the cap needs.
     */
    private fun scramble(word: String): Int {
        var h = word.hashCode()
        h = h xor (h ushr 16)
        h *= 0x85ebca6b.toInt()
        h = h xor (h ushr 13)
        h *= 0xc2b2ae35.toInt()
        return h xor (h ushr 16)
    }

    /** The same order for words that already have a prior: ties by [scramble], never by spelling. */
    internal val BEST_PRIOR_FIRST: Comparator<IndexedWord> =
        compareByDescending<IndexedWord> { it.prior }
            .thenBy { scramble(it.word) }
            .thenBy { it.word }

    /** [BEST_FIRST] reversed, so a bounded heap's head is the entry a better candidate evicts. */
    private val WORST_FIRST: Comparator<Pair<String, Int>> = BEST_FIRST.reversed()

    /**
     * Whether an entry belongs in the index.
     *
     * Mirrors the filter in upstream's `addWords`: no non-words, nothing shorter than two code
     * points, nothing rarer than [MIN_PROBABILITY], no all-uppercase forms where the script has
     * cases, and no offensive words when [blockOffensive] is set. That last one is a user setting
     * the rest of the keyboard honours, so a swipe candidate must honour it too.
     */
    fun shouldIndex(
        word: String,
        probability: Int,
        isNotAWord: Boolean,
        isOffensive: Boolean,
        blockOffensive: Boolean,
        scriptHasCases: Boolean,
    ): Boolean {
        if (isNotAWord) return false
        if (word.codePointCount(0, word.length) < 2) return false
        if (probability <= MIN_PROBABILITY) return false
        if (isOffensive && blockOffensive) return false
        if (scriptHasCases && word.uppercase() == word) return false
        return true
    }

    /**
     * Keeps the [cap] most probable words it is shown, and nothing else.
     *
     * A bounded heap rather than "collect everything and sort": only `cap` words are ever live, so
     * walking a million-word dictionary costs what the index costs and not what the dictionary
     * does.
     */
    class BoundedTop(private val cap: Int) {
        private val heap = PriorityQueue(maxOf(1, minOf(cap, 1024)), WORST_FIRST)

        fun add(word: String, probability: Int) {
            if (cap <= 0) return
            val candidate = word to probability
            if (heap.size < cap) {
                heap.add(candidate)
                return
            }
            val worst = heap.peek() ?: return
            if (WORST_FIRST.compare(worst, candidate) < 0) {
                heap.poll()
                heap.add(candidate)
            }
        }

        /** The kept words with their frequencies, most probable first. */
        fun kept(): List<Pair<String, Int>> = heap.sortedWith(BEST_FIRST)

        /** The kept words, most probable first, with rank-normalised priors. */
        fun result(): List<IndexedWord> = fromProbabilities(heap.toList(), cap)
    }

    /**
     * The [cap] most probable of [words], each with a prior rank-normalised into `0f..1f` within
     * this source alone. Highest probability gets `1f`.
     */
    fun fromProbabilities(words: List<Pair<String, Int>>, cap: Int): List<IndexedWord> {
        if (words.isEmpty() || cap <= 0) return emptyList()
        val kept = words.sortedWith(BEST_FIRST).take(cap)
        val size = kept.size
        return kept.mapIndexed { rank, (word, _) ->
            IndexedWord(word, if (size == 1) 1f else 1f - rank.toFloat() / (size - 1))
        }
    }

    /**
     * One index from several sources, keeping the higher prior where a word appears twice, and
     * **capped**.
     *
     * The cap has to be applied here and not only per dictionary. Each dictionary is walked with
     * its own cap, so two of them — "Czech and English from one vocabulary", which is the spec's
     * goal 2 and the designed-for case — produced an index of twice the size the 50 ms budget was
     * measured against. The p95 is close to linear in index size, so a bilingual user got roughly
     * 75 ms where 39.5 ms was measured, and the recall paid to lower the cap bought nothing.
     *
     * It also kept the merged index under `WordIndex.MAX_WORDS`; above that the persisted index is
     * rejected on every read, and a 275-second dictionary walk repeats on every process start
     * forever.
     */
    fun merge(sources: List<List<IndexedWord>>, cap: Int = DEFAULT_CAP): WordIndex {
        val best = HashMap<String, Float>()
        for (source in sources) {
            for (word in source) {
                val current = best[word.word]
                if (current == null || word.prior > current) best[word.word] = word.prior
            }
        }
        // Same tie-break as BEST_FIRST, for the same reasons: this is where the final cut happens,
        // sorting by prior alone left ties to HashMap iteration order, and sorting by the word
        // would evict every accented word at the boundary.
        return WordIndex(
            best.map { IndexedWord(it.key, it.value) }
                .sortedWith(BEST_PRIOR_FIRST)
                .take(cap)
        )
    }

    /**
     * Walks the `.dict` at [file] and returns its [cap] most probable indexable words.
     *
     * The walk is the one part of this file that cannot run in a unit test: `BinaryDictionary`
     * needs the native library, which the JVM does not have — this project's own `DictionaryTest`
     * notes the same thing. Everything it feeds is tested, including over a real word list.
     *
     * Slow by nature: trie order, two JNI calls and a full `WordProperty` per word. Never call it
     * on the UI thread.
     *
     * **Throws if the walk cannot run**, deliberately. It used to catch `Throwable` and return an
     * empty list, which made an unreadable dictionary indistinguishable from one with nothing worth
     * indexing — and emptiness is cached, so a dictionary that failed once stayed unswipeable for
     * the life of the install. The one caller catches per file, so one bad dictionary still costs
     * only itself; what it can no longer do is mistake the failure for an answer.
     */
    fun fromDictionaryFile(
        file: File,
        cap: Int = DEFAULT_CAP,
        blockOffensive: Boolean = true,
    ): List<IndexedWord> = fromProbabilities(sourceFrom(file, cap, blockOffensive).words, cap)

    /** The walk behind [fromDictionaryFile], with the frequencies and the language it found. */
    fun sourceFrom(
        file: File,
        cap: Int = DEFAULT_CAP,
        blockOffensive: Boolean = true,
    ): SourceWords {
        // Throwing, not returning empty. `getDictionaryFileHeaderOrNull` swallows the IOException
        // that a corrupt or truncated header raises and answers null, which is the likeliest shape
        // of an unreadable dictionary on a device -- and an empty answer gets cached.
        val header = DictionaryInfoUtils.getDictionaryFileHeaderOrNull(file)
            ?: throw IOException("no readable dictionary header in ${file.name}")
        val locale = header.mLocaleString.constructLocale()
        val dict = BinaryDictionary(
            file.absolutePath, 0, file.length(), false, locale, header.mIdString, false
        )
        return try {
            // Also a throw: `openNative` returns 0 rather than raising, so this is the other way a
            // dictionary the native side cannot open used to look like one with nothing in it.
            if (!dict.isValidDictionary) throw IOException("could not open ${file.name}")
            val scriptHasCases = ScriptUtils.scriptSupportsUppercase(locale)
            val collector = BoundedTop(cap)
            var token = 0
            do {
                val next = dict.getNextWordProperty(token)
                val property = next.mWordProperty
                if (property != null) {
                    val probability = property.mProbabilityInfo.mProbability
                    if (shouldIndex(property.mWord, probability, property.mIsNotAWord,
                            property.mIsPossiblyOffensive, blockOffensive, scriptHasCases)) {
                        collector.add(property.mWord, probability)
                    }
                }
                token = next.mNextToken
            } while (token != 0)
            SourceWords(header.mLocaleString, collector.kept())
        } finally {
            // Closed on every path: a throw here used to leak the native handle and the mmap for
            // the life of the process, and the catch that used to be below swallowed the throw.
            dict.close()
        }
    }
}
