// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.tools.dict

import helium314.keyboard.latin.makedict.DictIO
import helium314.keyboard.latin.makedict.FusionDictionary
import org.junit.Assume
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals

/** Robolectric because reading a combined file goes through code that logs. */
@RunWith(RobolectricTestRunner::class)
class EvaluateTest {

    private fun dictOf(vararg lines: String): FusionDictionary {
        val file = File.createTempFile("eval", ".combined").also { it.deleteOnExit() }
        file.writeText(
            "dictionary=ngram:cs,locale=cs,description=fixture,date=1766275200,version=1\n" +
                lines.joinToString("\n") + "\n"
        )
        return DictIO.readCombinedDictionary(file.absolutePath)
    }

    @Test fun aFirstWordWithNoSuccessorsCountsAsAMiss() {
        // "kam" is not in the table at all. A word the table cannot answer for is a miss, not a pair
        // to skip -- skipping it would make the headline rate measure only the words that worked.
        val table = dictOf(
            " word=ja,f=1",
            "  bigram=nevim,f=200",
            " word=nevim,f=1",
        )
        val heldOut = dictOf(
            " word=ja,f=1",
            "  bigram=nevim,f=1",
            " word=kam,f=1",
            "  bigram=jit,f=1",
            " word=nevim,f=1",
            " word=jit,f=1",
        )
        val score = evaluate(table, heldOut)
        assertEquals(2, score.pairs, "the unanswerable pair was dropped from the denominator")
        assertEquals(0.5, score.nonEmptyRate, 1e-9)
        assertEquals(0.5, score.top1, 1e-9)
    }

    @Test fun top3CountsAHitAnywhereInTheFirstThree() {
        val table = dictOf(
            " word=ja,f=1",
            "  bigram=mam,f=240",
            "  bigram=jsem,f=180",
            "  bigram=nevim,f=120",
            "  bigram=byl,f=60",
            " word=mam,f=1",
            " word=jsem,f=1",
            " word=nevim,f=1",
            " word=byl,f=1",
        )
        val heldOut = dictOf(" word=ja,f=1", "  bigram=nevim,f=1", " word=nevim,f=1")
        val score = evaluate(table, heldOut)
        assertEquals(0.0, score.top1, 1e-9, "the third successor was counted as the first")
        assertEquals(1.0, score.top3, 1e-9, "a hit at rank three was not counted")
    }

    @Test fun aHitBelowRankThreeIsNotATop3Hit() {
        val table = dictOf(
            " word=ja,f=1",
            "  bigram=mam,f=240",
            "  bigram=jsem,f=180",
            "  bigram=nevim,f=120",
            "  bigram=byl,f=60",
            " word=mam,f=1",
            " word=jsem,f=1",
            " word=nevim,f=1",
            " word=byl,f=1",
        )
        val heldOut = dictOf(" word=ja,f=1", "  bigram=byl,f=1", " word=byl,f=1")
        assertEquals(0.0, evaluate(table, heldOut).top3, 1e-9, "rank four was counted in the top three")
    }

    @Test fun nonEmptyRateIgnoresWhetherThePredictionWasRight() {
        val table = dictOf(
            " word=ja,f=1",
            "  bigram=mam,f=200",
            " word=mam,f=1",
        )
        val heldOut = dictOf(" word=ja,f=1", "  bigram=nevim,f=1", " word=nevim,f=1")
        val score = evaluate(table, heldOut)
        assertEquals(1.0, score.nonEmptyRate, 1e-9, "a wrong prediction is still a prediction")
        assertEquals(0.0, score.top1, 1e-9)
        assertEquals(0.0, score.top3, 1e-9)
    }

    /**
     * Scores the three corpus mixes against the real export. Skipped unless both are named:
     *
     * ```
     * ./gradlew :app:testInstrumentedUnitTest --tests '*EvaluateTest*' \
     *   -Dcorpus.dir=$HOME/tactus-czech-corpus -Dhistory=$HOME/tactus-czech-dict/history.combined
     * ```
     *
     * The export is what the keyboard learned from Olda's own typing, so it is biased toward what he
     * typed more than once and recently -- see `tools/dict/README.md`. It is never folded into a
     * built dictionary; it is only ever the thing the build is measured against.
     */
    @Test fun scoresTheRealMixes() {
        val corpus = System.getProperty("corpus.dir")
        Assume.assumeNotNull(corpus)
        val history = System.getProperty("history")
            ?: error("-Dhistory=<the exported user history .combined> is required with -Dcorpus.dir")
        val heldOut = DictIO.readCombinedDictionary(history)
        val workspace = createTempDirectory("ngram-mix").toFile()
        val scores = listOf("3:1", "1:1", "1:0").associateWith { mix ->
            val dir = File(workspace, mix.replace(":", "-"))
            buildCzechDict(
                corpusDir = File(corpus),
                outDir = dir,
                mix = mix,
                topK = System.getProperty("top.k")?.toInt() ?: 8,
                minUnigramCount = System.getProperty("min.unigram.count")?.toLong() ?: 2,
                unigramF = System.getProperty("unigram.f")?.toInt() ?: 1,
                minFileCount = System.getProperty("min.file.count")?.toLong() ?: 1,
            )
            evaluate(DictIO.readCombinedDictionary(File(dir, "ngram_cs.combined").absolutePath), heldOut)
        }
        println("| mix | pairs | non-empty | top-1 | top-3 |")
        println("|---|---|---|---|---|")
        scores.forEach { (mix, s) ->
            println("| $mix | ${s.pairs} | %.4f | %.4f | %.4f |".format(s.nonEmptyRate, s.top1, s.top3))
        }
        println("best top-3: ${scores.maxByOrNull { it.value.top3 }?.key}")
    }

    // The device resolves the previous word with tryLowerCaseSearch, so a sentence-initial capital
    // finds the folded entry. Matching exactly here would report a miss the phone would not make,
    // and it is the headline non-empty rate that the mix gets chosen on.
    @Test fun aSentenceInitialContextMatchesTheFoldedTable() {
        val table = dictOf(
            " word=nevim,f=1",
            "  bigram=co,f=200",
            " word=co,f=1",
        )
        val heldOut = dictOf(
            " word=Nevim,f=1",
            "  bigram=co,f=1",
            " word=co,f=1",
        )
        val score = evaluate(table, heldOut)
        assertEquals(1.0, score.top1, 1e-9, "a capitalised context word was counted as a miss")
    }
}
