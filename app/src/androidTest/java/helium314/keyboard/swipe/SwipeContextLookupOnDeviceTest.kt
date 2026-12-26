// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.swipe

import android.os.Build
import androidx.test.platform.app.InstrumentationRegistry
import helium314.keyboard.latin.DictionaryFacilitatorProvider
import helium314.keyboard.latin.NgramContext
import helium314.keyboard.latin.NgramContext.WordInfo
import helium314.keyboard.latin.dictionary.Dictionary
import helium314.keyboard.latin.settings.Settings
import org.junit.Test
import java.io.File
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.test.assertTrue

/**
 * What F3's re-rank actually costs on this phone.
 *
 * `SwipeDecodeOnDeviceTest` cannot answer this. It drives `SwipeDecoder` directly through
 * `SwipeHarness`, which asks for three candidates and has no dictionary and no context, so it
 * measures the same thing before and after this feature and would have reported a reassuring number
 * that tested nothing.
 *
 * The decode itself barely changes: `max` only sizes the decoder's bounded best-of list and the
 * scoring loop runs over the whole surviving index either way. So the entire new cost of F3 is
 * `DECODE_WIDTH` calls to `getLanguageAnswers` per gesture, and that is what this times, against
 * the real dictionaries, in the app's own process, with ART warmed up.
 *
 * The budget it has to fit inside is the spec's **50 ms p95** for a whole decode.
 *
 * Needs the main dictionary, which every build extracts on first run, so it needs no pushed
 * fixture. It writes to `getExternalFilesDir` rather than `filesDir` so the report can be pulled
 * from a package that is not debuggable.
 */
class SwipeContextLookupOnDeviceTest {

    @Test fun measureContextLookupCostOnThisDevice() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val locale = Locale.forLanguageTag("en-US")

        // Without this the main dictionary never loads. resetDictionaries hands the work to a
        // coroutine that reads Settings.getValues(), which is null in a test process because nothing
        // played the part of LatinIME.onCreate -- it throws an NPE, no main dictionary is ever built,
        // and every lookup returns NOT_A_PROBABILITY in a fraction of a microsecond. The first run of
        // this test did exactly that and reported a beautiful 3us per gesture that measured nothing.
        Settings.init(context)
        Settings.getInstance().loadSettings(context)

        val facilitator = DictionaryFacilitatorProvider.getDictionaryFacilitator(false)
        facilitator.resetDictionaries(
            context, locale,
            /* useContactsDict = */ false, /* useAppsDict = */ false,
            /* usePersonalizedDicts = */ false, /* forceReloadMainDictionary = */ false,
            /* dictNamePrefix = */ "", /* listener = */ null,
        )
        facilitator.waitForLoadingMainDictionaries(30, TimeUnit.SECONDS)

        val ngram = NgramContext(WordInfo("the"))
        // Words a bigram may or may not exist for; the lookup costs the same either way, which is
        // the point -- a miss is not a shortcut.
        val words = listOf("same", "quick", "brown", "xylophone", "keyboard", "and", "other", "zzzz")

        var known = 0
        repeat(WARMUP) { for (w in words) if (facilitator.getLanguageAnswers(ngram, w).first().probability != Dictionary.NOT_A_PROBABILITY) known++ }

        // The guard that makes this a measurement rather than a number. If nothing was found, the
        // lookups returned early without reaching the dictionary and the timings below describe a
        // null check. Loud failure beats a reassuring figure.
        assertTrue(
            known > 0,
            "not one of  words had a bigram after \"the\" in  rounds -- the main " +
                "dictionary did not load, so the timings would have measured an early return",
        )

        val times = ArrayList<Long>(ROUNDS)
        repeat(ROUNDS) {
            val started = System.nanoTime()
            for (w in words) facilitator.getLanguageAnswers(ngram, w).first().probability
            times.add(System.nanoTime() - started)
        }
        times.sort()

        val perGestureMicros = times[times.size / 2] / 1000
        val p95Micros = times[(times.size * 95) / 100] / 1000

        val report = buildString {
            appendLine("# On-device context lookup measurement (F3)")
            appendLine("device: ${Build.MANUFACTURER} ${Build.MODEL}")
            appendLine("android: ${Build.VERSION.RELEASE} (sdk ${Build.VERSION.SDK_INT})")
            appendLine("locale: $locale")
            appendLine("lookups per round: ${words.size} (DECODE_WIDTH is ${SwipeSuggestions.DECODE_WIDTH})")
            appendLine("rounds measured: $ROUNDS, after $WARMUP warm-up rounds")
            appendLine("warm-up lookups that found a bigram: $known")
            appendLine()
            appendLine("per round (= per gesture): median=${perGestureMicros}us p95=${p95Micros}us")
            appendLine("per lookup: median=${times[times.size / 2] / 1000 / words.size}us")
            appendLine()
            appendLine("budget for a whole decode: 50000us p95")
        }

        val dir = context.getExternalFilesDir(null) ?: context.filesDir
        File(dir, "context-lookup-report.txt").writeText(report)

        assertTrue(times.isNotEmpty())
    }

    private companion object {
        const val WARMUP = 50
        const val ROUNDS = 500
    }
}
