// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.swipe

import com.android.inputmethod.latin.BinaryDictionary
import helium314.keyboard.latin.common.LocaleUtils.constructLocale
import helium314.keyboard.latin.dictionary.DictionaryInfoUtils
import helium314.keyboard.latin.utils.Log
import java.io.File

/**
 * Builds the decoder's vocabulary out of the dictionaries the user already has.
 *
 * Two jobs, and both exist because the vocabulary spans two languages. The **cap** keeps a
 * million-word dictionary inside the engine's memory budget. The **rank normalisation** makes
 * Czech and English comparable: `WordProperty`'s probability is normalised only within its own
 * dictionary, so without this one language would swamp the other at every word length.
 */
object IndexBuilder {
    private const val TAG = "SwipeIndexBuilder"

    /** How many words are kept per dictionary. A starting value; the baseline measurement against
     *  the 30 MB budget is what makes it answerable. */
    const val DEFAULT_CAP = 150_000

    /**
     * The [cap] most probable of [words], each with a prior rank-normalised into `0f..1f` within
     * this source alone. Highest probability gets `1f`.
     */
    fun fromProbabilities(words: List<Pair<String, Int>>, cap: Int): List<IndexedWord> {
        if (words.isEmpty() || cap <= 0) return emptyList()
        val kept = words.sortedByDescending { it.second }.take(cap)
        val size = kept.size
        return kept.mapIndexed { rank, (word, _) ->
            IndexedWord(word, if (size == 1) 1f else 1f - rank.toFloat() / (size - 1))
        }
    }

    /** One index from several sources, keeping the higher prior where a word appears twice. */
    fun merge(sources: List<List<IndexedWord>>): WordIndex {
        val best = HashMap<String, Float>()
        for (source in sources) {
            for (word in source) {
                val current = best[word.word]
                if (current == null || word.prior > current) best[word.word] = word.prior
            }
        }
        return WordIndex(best.map { IndexedWord(it.key, it.value) }.sortedByDescending { it.prior })
    }

    /**
     * Walks the `.dict` at [file] and returns its [cap] most probable words.
     *
     * The walk is the one part of this file that cannot run in a unit test: `BinaryDictionary`
     * needs the native library, which the JVM does not have — this project's own `DictionaryTest`
     * notes the same thing. Everything it feeds is tested, including against a real word list.
     *
     * Slow by nature: trie order, two JNI calls and a full `WordProperty` per word. Never call it
     * on the UI thread.
     */
    fun fromDictionaryFile(file: File, cap: Int = DEFAULT_CAP): List<IndexedWord> = try {
        val header = DictionaryInfoUtils.getDictionaryFileHeaderOrNull(file)
            ?: return emptyList()
        val dict = BinaryDictionary(
            file.absolutePath, 0, file.length(), false,
            header.mLocaleString.constructLocale(), header.mIdString, false
        )
        val words = ArrayList<Pair<String, Int>>()
        var token = 0
        do {
            val next = dict.getNextWordProperty(token)
            val property = next.mWordProperty
            if (property != null && property.mWord.isNotEmpty()) {
                words.add(property.mWord to property.mProbabilityInfo.mProbability)
            }
            token = next.mNextToken
        } while (token != 0)
        dict.close()
        fromProbabilities(words, cap)
    } catch (e: Throwable) {
        Log.w(TAG, "could not walk dictionary ${file.name}", e)
        emptyList()
    }
}
