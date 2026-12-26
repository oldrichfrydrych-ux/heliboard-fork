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
import helium314.keyboard.latin.dictionary.DictionaryFactory
import helium314.keyboard.latin.dictionary.DictionaryInfoUtils
import helium314.keyboard.latin.dictionary.ReadOnlyBinaryDictionary
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.settings.SettingsValuesForSuggestion
import org.junit.Assume
import org.junit.Test
import java.io.File
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.test.assertTrue

/**
 * Installs the real Czech next-word dictionary and checks that Czech words now get successors.
 *
 * Push the built file into the app's own external directory first, which is the one place both
 * `adb` and the app can reach on a non-debuggable build:
 *
 * ```
 * adb push ngram_cs.dict /sdcard/Android/data/cz.olda.keyboard.debug/files/ngram_cs.dict
 * tools/run-device-tests.sh helium314.keyboard.dict.InstallCzechDictTest
 * ```
 *
 * The install is deliberately permanent: the point is that the keyboard keeps predicting afterwards.
 * `adb install -r` preserves app data, so restoring the `optimized` build at the end of the run
 * leaves the dictionary in place.
 */
class InstallCzechDictTest {

    @Test fun theRealDictionaryInstallsAndPredictsCzech() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        // Without these, resetDictionaries throws inside its own coroutine and no main dictionary is
        // ever built, so every lookup answers NOT_A_PROBABILITY and looks exactly like a genuine
        // miss. NgramDictOnDeviceTest's KDoc says so; leaving them out here cost a wrong finding.
        Settings.init(context)
        Settings.getInstance().loadSettings(context)

        val staged = File(context.getExternalFilesDir(null), STAGED)
        Assume.assumeTrue(
            "push the built dictionary to ${staged.absolutePath} first",
            staged.isFile && staged.length() > 0,
        )

        val locale = czechCacheLocale(context)
        val cacheDir = File(DictionaryInfoUtils.getCacheDirectoryForLocale(locale, context)!!)
        val before = cacheDir.listFiles()?.map { it.name }?.toSet().orEmpty()

        val target = File(cacheDir, NGRAM_DICT_NAME)
        target.delete()
        staged.copyTo(target, overwrite = true)

        val after = cacheDir.listFiles()?.map { it.name }?.toSet().orEmpty()
        assertTrue(after.containsAll(before), "installing removed ${before - after}")

        // Does the keyboard's own loader admit the file? This is the check that matters: the main
        // collection is what every lookup goes through, and a file it declines is a file the strip
        // never sees. The type comes from the header's mIdString, so `ngram` appearing here means
        // our dictionary loaded beside `main` rather than instead of it.
        val loadedTypes = DictionaryFactory.getMainDictsForLocale(context, locale, false)
            .map { it.mDictType }

        // getNgramProbability is this fork's own helper and reads the MAIN dictionary only
        // (DictionaryFacilitator.java:136), so it is a diagnostic here, not the verdict.
        val facilitator = resetCzechDictionaries(context, locale)
        val probed = PROBES.associateWith { (first, second) ->
            facilitator.getLanguageAnswers(NgramContext(WordInfo(first)), second).first().probability
        }

        // And straight off the installed file, for what the strip would actually offer.
        val offered = PROBES.map { it.first }.distinct().associateWith { first ->
            predictionsAfter(target, locale, first).take(5)
        }

        // Words that are Czech and English at once. Dictionary::getPredictions applies no locale
        // weighting and our words sit at unigram f=1, so English successors anchored on real
        // frequencies could outrank ours. Recorded rather than asserted: this reads one locale's
        // dictionaries, so it shows what Czech offers, not yet how it ranks against English.
        val shared = SHARED_WITH_ENGLISH.associateWith { word ->
            val successors = predictionsAfter(target, locale, word).take(3)
            val top = successors.firstOrNull()
            successors to top?.let {
                facilitator.getLanguageAnswers(NgramContext(WordInfo(word)), it).first().probability
            }
        }

        writeReport(context, locale, target, before, after, loadedTypes, probed, offered, shared)

        assertTrue(
            NGRAM_TYPE in loadedTypes,
            "the keyboard's loader did not admit the dictionary; it loaded $loadedTypes",
        )
        assertTrue(
            Dictionary.TYPE_MAIN in loadedTypes,
            "the dictionary displaced the main one; loaded $loadedTypes",
        )
        val silent = offered.filterValues { it.isEmpty() }.keys
        assertTrue(silent.isEmpty(), "these words produce an empty strip: $silent")
    }

    private fun predictionsAfter(dictFile: File, locale: Locale, word: String): List<String> {
        val dict = ReadOnlyBinaryDictionary(
            dictFile.absolutePath, 0, dictFile.length(), false, locale, NGRAM_TYPE,
        )
        try {
            if (!dict.isValidDictionary) return emptyList()
            return dict.getSuggestions(
                ComposedData(InputPointers(1), false, ""),
                NgramContext(WordInfo(word)),
                0L,
                SettingsValuesForSuggestion(false, false),
                0,
                1f,
                floatArrayOf(Dictionary.NOT_A_WEIGHT_OF_LANG_MODEL_VS_SPATIAL_MODEL),
            ).orEmpty()
                .sortedByDescending { it.score }
                .map { it.word }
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

    private fun czechCacheLocale(context: Context): Locale =
        listOf(Locale.forLanguageTag("cs-CZ"), Locale.forLanguageTag("cs")).firstOrNull { locale ->
            DictionaryInfoUtils.getCacheDirectoryForLocale(locale, context)
                ?.let { File(it).listFiles()?.any { f -> f.name.endsWith(".dict") } } == true
        } ?: Locale.forLanguageTag("cs")

    private fun writeReport(
        context: Context,
        locale: Locale,
        installed: File,
        before: Set<String>,
        after: Set<String>,
        loadedTypes: List<String>,
        probed: Map<Pair<String, String>, Int>,
        offered: Map<String, List<String>>,
        shared: Map<String, Pair<List<String>, Int?>>,
    ) {
        val report = buildString {
            appendLine("# The real Czech next-word dictionary, on the phone")
            appendLine("locale: ${locale.toLanguageTag()}")
            appendLine("installed: ${installed.absolutePath}, ${installed.length()} bytes")
            appendLine("dictionaries before: ${before.sorted()}")
            appendLine("dictionaries after:  ${after.sorted()}")
            appendLine("types the loader admitted: $loadedTypes")
            appendLine()
            appendLine("## what getNgramProbability says (main dictionary only -- diagnostic)")
            probed.forEach { (pair, probability) ->
                appendLine("  ${pair.first} -> ${pair.second}: $probability")
            }
            appendLine()
            appendLine("## what the strip would offer")
            offered.forEach { (word, successors) -> appendLine("  $word: $successors") }
            appendLine()
            appendLine("## words Czech shares with English (Czech side only -- see the note)")
            shared.forEach { (word, pair) ->
                appendLine("  $word: ${pair.first}, top successor's probability ${pair.second}")
            }
        }
        val dir = context.getExternalFilesDir(null) ?: context.filesDir
        File(dir, "czech-dict-install-report.txt").writeText(report)
    }

    private companion object {
        const val STAGED = "ngram_cs.dict"
        const val NGRAM_TYPE = "ngram"
        const val NGRAM_DICT_NAME = "ngram_user.dict"

        /**
         * Pairs taken from the built table by hand, so a failure says the install went wrong rather
         * than that Czech is unpredictable. Everyday words, the kind a phone types.
         */
        val PROBES = listOf(
            "nevím" to "co",
            "dobrý" to "den",
            "mám" to "to",
            "je" to "to",
        )

        /** Czech words that are also English words, where English bigrams could compete. */
        val SHARED_WITH_ENGLISH = listOf("to", "a", "on", "ten", "me")
    }
}
