// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.dict

import android.content.Context
import androidx.test.platform.app.InstrumentationRegistry
import helium314.keyboard.latin.DictionaryFacilitator
import helium314.keyboard.latin.DictionaryFacilitatorProvider
import helium314.keyboard.latin.NgramContext
import helium314.keyboard.latin.NgramContext.WordInfo
import helium314.keyboard.latin.common.ComposedData
import helium314.keyboard.latin.common.InputPointers
import helium314.keyboard.latin.dictionary.Dictionary
import helium314.keyboard.latin.dictionary.DictionaryInfoUtils
import helium314.keyboard.latin.dictionary.ReadOnlyBinaryDictionary
import helium314.keyboard.latin.makedict.DictIO
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.settings.SettingsValuesForSuggestion
import org.junit.After
import org.junit.Test
import java.io.File
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.test.assertTrue
import kotlin.test.assertEquals

/**
 * Whether a dictionary whose header type is not `main` loads *beside* the locale's existing main
 * dictionary and is consulted for predictions.
 *
 * The whole design of the Czech bigram dictionary rests on this, and until this test ran it was a
 * code reading only: the type comes from `header.mIdString` rather than from the filename
 * (`NewDictionaryDialog.kt:73`), `getCachedDictsForLocale` is a bare `listFiles()`
 * (`DictionaryInfoUtils.kt:117`), `getMainDictsForLocale` keeps one dictionary per distinct type,
 * and `DictionaryCollection` queries every dictionary it holds
 * (`DictionaryCollection.java:62`, `:51`). If that chain holds, Olda's hand-added Czech dictionary
 * keeps doing its job and the new file only adds bigrams. If it does not, the design falls back to
 * replacing his dictionary, which is a different plan.
 *
 * ### Why there is no `Keyboard` here
 *
 * `DictionaryFacilitator.getSuggestionResults` needs a `Keyboard` for its proximity info, and
 * building one outside the IME is a large detour for a value the prediction path never reads --
 * with no input, the JNI layer calls `Dictionary::getPredictions` and leaves `pInfo` alone
 * (`com_android_inputmethod_latin_BinaryDictionary.cpp:247`). So the facilitator is asked through
 * `getNgramProbability`, which goes to the same `DictionaryCollection` and proves the file is in it,
 * and the prediction path itself is exercised directly against the installed file with a null
 * proximity handle.
 *
 * ### Why the words are nonsense
 *
 * `zzahoj`, `zzjak`, `zzco` cannot be in any real dictionary, so a prediction for them can only have
 * come from the file this test installed. The test checks that first -- before installing anything
 * -- so a pass cannot be a pre-existing entry wearing this test's clothes.
 *
 * Needs `Settings.init` and `loadSettings`: without them `resetDictionaries` throws inside its own
 * coroutine, no main dictionary is ever built, and every lookup returns in well under a microsecond.
 * `SwipeContextLookupOnDeviceTest` learned that the expensive way.
 */
class NgramDictOnDeviceTest {

    private var stashed: File? = null
    private var stashedDir: File? = null

    @Test fun aNonMainDictionaryLoadsBesideTheMainOneAndPredicts() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        Settings.init(context)
        Settings.getInstance().loadSettings(context)

        val locale = czechCacheLocale(context)
        val cacheDir = File(DictionaryInfoUtils.getCacheDirectoryForLocale(locale, context)!!)
        val before = cacheDir.listFiles()?.map { it.name }?.toSet().orEmpty()

        // Control: nothing predicts these before the file exists. The control phase deletes whatever
        // ngram dictionary is installed, and this phone's is the real Czech one -- put it back.
        stashNgramDict(cacheDir)
        removeNgramDict(cacheDir)
        val control = resetCzechDictionaries(context, locale)
        assertEquals(
            Dictionary.NOT_A_PROBABILITY, control.getLanguageAnswers(NgramContext(WordInfo(FIRST)), SECOND).first().probability,
            "\"$FIRST $SECOND\" was already known before this test installed anything",
        )

        val installed = installNgramDict(context, locale, TOY_COMBINED)
        assertTrue(installed.isFile && installed.length() > 0, "no dictionary was written")

        val after = cacheDir.listFiles()?.map { it.name }?.toSet().orEmpty()
        assertTrue(
            after.containsAll(before),
            "installing removed ${before - after} from $cacheDir -- a non-main type must not clobber anything",
        )

        val facilitator = resetCzechDictionaries(context, locale)
        val probability = facilitator.getLanguageAnswers(NgramContext(WordInfo(FIRST)), SECOND).first().probability
        assertTrue(
            probability != Dictionary.NOT_A_PROBABILITY,
            "the main collection does not know \"$FIRST $SECOND\", so the ngram dictionary was not loaded into it",
        )

        val predictions = predictionsAfter(installed, locale, FIRST)
        assertTrue(
            SECOND in predictions && THIRD in predictions,
            "predictions after \"$FIRST\" were $predictions",
        )

        writeReport(context, locale, before, probability, predictions)
    }

    /**
     * What a bigram's `f=` actually buys, measured rather than assumed.
     *
     * These build into the app's own cache directory and are read straight back: the question is
     * what `Ver2DictEncoder` does with the number, and
     * [aNonMainDictionaryLoadsBesideTheMainOneAndPredicts] already pinned the facilitator.
     */
    @Test fun bigramRankingFollowsTheAbsoluteFrequency() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val dict = buildDict(context, "ranking", RANKING_COMBINED)
        val ordered = predictionsAfter(dict, Locale.forLanguageTag("cs"), FIRST)
        assertEquals(listOf("zztri", "zzdva", "zzjedna"), ordered, "f=240, f=120, f=20 should rank in that order")
    }

    @Test fun aLowUnigramProbabilityStillCarriesItsBigrams() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val dict = buildDict(context, "lowunigram", LOW_UNIGRAM_COMBINED)
        assertTrue("zztri" in predictionsAfter(dict, Locale.forLanguageTag("cs"), FIRST))
    }

    /**
     * A prediction's score is anchored on its **target word's own unigram**, not on the strength of
     * the bigram. `probability = unigram + (step + 1) * (255 - unigram) / 16.5`
     * (`probability_utils.h:41`), so a word with a high unigram and no bigram preference at all
     * outranks a low-unigram word with a strong one.
     *
     * `zzdva` has unigram 200 and bigram 200: `makeBigramFlags` keeps `frequency = bigramFrequency`
     * only while `unigramFrequency <= bigramFrequency`, and the step then discretizes to 0
     * (`BinaryDictEncoderUtils.java:556`, `:597`) -- yet it still scores about 203. `zzjedna` has
     * unigram 1 and bigram 100, which is step 5, and scores about 93.
     *
     * **What that means for the pipeline:** a low unigram buys the full 16 steps of separation
     * between our own successors, which is what matters while ours are the only Czech bigrams. It
     * also puts a ceiling under them relative to any *other* dictionary's words -- which is the
     * mechanism behind the spec's worry that English predictions may crowd the Czech ones in the
     * bilingual layout, since the prediction path applies no locale weighting.
     */
    @Test fun aPredictionsScoreIsAnchoredOnItsTargetsUnigram() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val dict = buildDict(context, "anchored", ANCHORED_COMBINED)
        val scores = predictionScores(dict, Locale.forLanguageTag("cs"), FIRST).toMap()
        assertTrue(
            scores.getValue("zzdva") > scores.getValue("zzjedna"),
            "expected the high-unigram word to win on its unigram alone, got $scores",
        )
    }

    /**
     * Builds a `.dict` from combined text and puts it in the locale's cache directory under the
     * type its own header declares, which is how [helium314.keyboard.settings.dialogs.NewDictionaryDialog]
     * names it.
     */
    private fun installNgramDict(context: Context, locale: Locale, combinedText: String): File {
        val binary = buildDict(context, "ngram-staging", combinedText)
        val target = File(DictionaryInfoUtils.getCacheDirectoryForLocale(locale, context)!!, NGRAM_DICT_NAME)
        target.delete()
        binary.copyTo(target)
        binary.delete()
        return target
    }

    /** Builds a `.dict` from combined text in the app's cache directory and leaves it there. */
    private fun buildDict(context: Context, name: String, combinedText: String): File {
        val staging = File(context.cacheDir, "$name.combined")
        staging.writeText(combinedText)
        val binary = File(context.cacheDir, "$name.dict")
        binary.delete()
        DictIO.writeBinaryDictionary(binary.absolutePath, DictIO.readCombinedDictionary(staging.absolutePath))
        staging.delete()
        return binary
    }

    private fun removeNgramDict(cacheDir: File) {
        File(cacheDir, NGRAM_DICT_NAME).delete()
    }

    /**
     * Copies the installed ngram dictionary aside, if there is one, so [restoreNgramDict] can put it
     * back. Without this the test replaces the phone's real Czech next-word dictionary with a
     * three-word toy and every assertion still passes -- Czech predictions would simply be empty
     * again, which is the symptom the dictionary exists to fix.
     */
    private fun stashNgramDict(cacheDir: File) {
        stashedDir = cacheDir
        val live = File(cacheDir, NGRAM_DICT_NAME)
        stashed = if (live.isFile) {
            File(cacheDir, "$NGRAM_DICT_NAME.stashed").also { live.copyTo(it, overwrite = true) }
        } else {
            null
        }
    }

    @After fun restoreNgramDict() {
        val cacheDir = stashedDir ?: return
        val live = File(cacheDir, NGRAM_DICT_NAME)
        live.delete()
        stashed?.let { backup ->
            backup.copyTo(live, overwrite = true)
            backup.delete()
        }
        stashed = null
        stashedDir = null
    }

    /**
     * The successors the prediction path offers for [word], strongest first.
     *
     * **The dictionary hands them back weakest first.** `SuggestionResults::outputSuggestions`
     * pops a priority queue whose top is the lowest score and writes them out in pop order
     * (`suggestion_results.cpp:28`), so the raw array is ascending. Nothing downstream depends on
     * that -- `DictionaryFacilitatorImpl` pours the results into a score-ordered `TreeSet` -- but a
     * test that reads the array directly has to sort, or it measures the container instead of the
     * dictionary. The first run of [bigramRankingFollowsTheAbsoluteFrequency] measured the
     * container.
     */
    private fun predictionsAfter(dictFile: File, locale: Locale, word: String): List<String> =
        predictionScores(dictFile, locale, word).map { it.first }

    /** [predictionsAfter] with the scores, strongest first. */
    private fun predictionScores(dictFile: File, locale: Locale, word: String): List<Pair<String, Int>> {
        val dict = ReadOnlyBinaryDictionary(
            dictFile.absolutePath, 0, dictFile.length(), false, locale, NGRAM_TYPE,
        )
        try {
            if (!dict.isValidDictionary) return emptyList()
            val suggestions = dict.getSuggestions(
                ComposedData(InputPointers(1), false, ""),
                NgramContext(WordInfo(word)),
                0L, // no proximity info: the prediction path never reads it
                SettingsValuesForSuggestion(false, false),
                0,
                1f,
                floatArrayOf(Dictionary.NOT_A_WEIGHT_OF_LANG_MODEL_VS_SPATIAL_MODEL),
            )
            return suggestions.orEmpty()
                .map { it.word to it.score }
                .sortedByDescending { it.second }
        } finally {
            dict.close()
        }
    }

    private fun resetCzechDictionaries(context: Context, locale: Locale): DictionaryFacilitator {
        val facilitator = DictionaryFacilitatorProvider.getDictionaryFacilitator(false)
        facilitator.resetDictionaries(
            context, locale,
            /* useContactsDict = */ false, /* useAppsDict = */ false,
            /* usePersonalizedDicts = */ false, /* forceReloadMainDictionary = */ true,
            /* dictNamePrefix = */ "", /* listener = */ null,
        )
        facilitator.waitForLoadingMainDictionaries(30, TimeUnit.SECONDS)
        return facilitator
    }

    /**
     * The Czech locale this phone actually keeps its dictionaries under. The subtype may be `cs` or
     * `cs_CZ`, and `getCacheDirectoryForLocale` keys the directory on the language tag, so the one
     * holding dictionaries is the one that matters. Falls back to plain `cs`, which is what a fresh
     * install would use.
     */
    private fun czechCacheLocale(context: Context): Locale =
        listOf(Locale.forLanguageTag("cs-CZ"), Locale.forLanguageTag("cs")).firstOrNull { locale ->
            DictionaryInfoUtils.getCacheDirectoryForLocale(locale, context)
                ?.let { File(it).listFiles()?.any { f -> f.name.endsWith(".dict") } } == true
        } ?: Locale.forLanguageTag("cs")

    private fun writeReport(
        context: Context, locale: Locale, before: Set<String>, probability: Int, predictions: List<String>,
    ) {
        val report = buildString {
            appendLine("# On-device check: a non-main dictionary beside the main one")
            appendLine("locale used: ${locale.toLanguageTag()}")
            appendLine("dictionaries present before install: ${before.sorted()}")
            appendLine("main dictionary among them: ${before.any { it.startsWith("main") }}")
            appendLine("ngram probability for \"$FIRST $SECOND\": $probability")
            appendLine("predictions after \"$FIRST\": $predictions")
        }
        val dir = context.getExternalFilesDir(null) ?: context.filesDir
        File(dir, "ngram-dict-report.txt").writeText(report)
    }

    private companion object {
        const val NGRAM_TYPE = "ngram"
        const val NGRAM_DICT_NAME = "${NGRAM_TYPE}_${DictionaryInfoUtils.USER_DICTIONARY_SUFFIX}"

        // Nonsense on purpose: no real dictionary can contain these, so a hit proves provenance.
        const val FIRST = "zzahoj"
        const val SECOND = "zzjak"
        const val THIRD = "zzco"

        /**
         * One space before `word=`, two before `bigram=`; the fixture at
         * `app/src/test/resources/somelist.combined` is the reference for this format. The `f`
         * values here are deliberately unremarkable -- what they mean once the encoder discretizes
         * them is Task 2's question, not this one's.
         */
        val TOY_COMBINED = """
            dictionary=ngram:cs,locale=cs,description=toy ngram dictionary,date=1766275200,version=1
             word=$FIRST,f=100
              bigram=$SECOND,f=10
              bigram=$THIRD,f=10
             word=$SECOND,f=100
             word=$THIRD,f=100
        """.trimIndent() + "\n"

        private fun combined(vararg lines: String) =
            "dictionary=ngram:cs,locale=cs,description=fixture,date=1766275200,version=1\n" +
                lines.joinToString("\n") + "\n"

        /** Three successors of one word, spread across the frequency range, all with unigram f=1. */
        val RANKING_COMBINED = combined(
            " word=$FIRST,f=1",
            "  bigram=zztri,f=240",
            "  bigram=zzdva,f=120",
            "  bigram=zzjedna,f=20",
            " word=zzjedna,f=1",
            " word=zzdva,f=1",
            " word=zztri,f=1",
        )

        /** The conservative-wordlist case: the lowest unigram the pipeline would ever write. */
        val LOW_UNIGRAM_COMBINED = combined(
            " word=$FIRST,f=1",
            "  bigram=zztri,f=15",
            " word=zztri,f=1",
        )

        /** A high-unigram target with no bigram preference, against a low-unigram one with plenty. */
        val ANCHORED_COMBINED = combined(
            " word=$FIRST,f=1",
            "  bigram=zzdva,f=200",
            "  bigram=zzjedna,f=100",
            " word=zzdva,f=200",
            " word=zzjedna,f=1",
        )
    }
}
