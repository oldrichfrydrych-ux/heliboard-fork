// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.tools.dict

import helium314.keyboard.latin.makedict.CombinedInputOutput
import helium314.keyboard.latin.makedict.DictIO
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.io.StringWriter
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Robolectric because reading the file back goes through code that logs. */
@RunWith(RobolectricTestRunner::class)
class CombinedEmitterTest {

    private fun emit(
        counts: Counts,
        topK: Int = 8,
        minUnigramCount: Long = 1,
        unigramF: Int = 1,
    ): String = StringWriter().also { CombinedEmitter.emit(counts, topK, minUnigramCount, unigramF, it) }.toString()

    private fun write(text: String): File =
        File.createTempFile("emitted", ".combined").also { it.deleteOnExit(); it.writeText(text) }

    private fun wordsIn(text: String) =
        Regex("^ word=([^,]+),", RegexOption.MULTILINE).findAll(text).map { it.groupValues[1] }.toList()

    private fun bigramsOf(text: String, first: String): List<Pair<String, Int>> {
        val lines = text.lines()
        val start = lines.indexOfFirst { it.startsWith(" word=$first,") }
        if (start < 0) return emptyList()
        return lines.drop(start + 1).takeWhile { it.startsWith("  bigram=") }
            .map { line ->
                val m = Regex("^  bigram=([^,]+),f=(\\d+)$").find(line) ?: error("malformed: $line")
                m.groupValues[1] to m.groupValues[2].toInt()
            }
    }

    private val fiveSuccessors = Counts(
        unigrams = mapOf("ja" to 100L, "jsem" to 90L, "mam" to 80L, "byl" to 70L, "chci" to 60L, "vim" to 50L),
        bigrams = mapOf("ja" to mapOf("jsem" to 900L, "mam" to 400L, "byl" to 300L, "chci" to 200L, "vim" to 100L)),
    )

    @Test fun keepsTopKSuccessorsPerFirstWord() {
        val bigrams = bigramsOf(emit(fiveSuccessors, topK = 3), "ja")
        assertEquals(listOf("jsem", "mam", "byl"), bigrams.map { it.first }, "kept $bigrams")
    }

    @Test fun aStrongerSuccessorGetsAHigherBigramF() {
        val bigrams = bigramsOf(emit(fiveSuccessors), "ja")
        val fs = bigrams.map { it.second }
        assertEquals(fs.sortedDescending(), fs, "f values are not in descending order: $bigrams")
        assertTrue(fs.first() > fs.last(), "the strongest and weakest successor got the same f: $bigrams")
    }

    @Test fun everyBigramTargetIsAlsoAWord() {
        // "vim" is seen 50 times, under the threshold, so the pair pointing at it cannot be written:
        // Ver2DictEncoder dereferences the target's node and would throw on a dangling one.
        val text = emit(fiveSuccessors, minUnigramCount = 60)
        val words = wordsIn(text).toSet()
        val targets = Regex("^  bigram=([^,]+),", RegexOption.MULTILINE).findAll(text).map { it.groupValues[1] }.toList()
        assertTrue(targets.isNotEmpty(), "nothing was emitted to check")
        assertTrue(targets.all { it in words }, "dangling targets: ${targets.filterNot { it in words }}")
        assertTrue("vim" !in words, "a word under the threshold survived")
    }

    @Test fun aWordInNoKeptPairIsNotEmitted() {
        // Every word in this file is a word the keyboard starts believing in, and a word it believes
        // in is a word it stops correcting. The format needs a word=  line for each bigram's target
        // and nothing else, so a word that neither leads nor follows has no business being here.
        // Measured against the real corpus: a 3.9 GB subtitle half puts AA, Freund and Strawberry
        // over any sane threshold, and none of them is in a pair worth keeping.
        val counts = Counts(
            unigrams = mapOf("ja" to 100L, "nevim" to 90L, "Strawberry" to 80L),
            bigrams = mapOf("ja" to mapOf("nevim" to 500L)),
        )
        val words = wordsIn(emit(counts)).toSet()
        assertEquals(setOf("ja", "nevim"), words, "kept $words")
    }

    @Test fun unigramsGetTheConservativeProbability() {
        val text = emit(fiveSuccessors, unigramF = 3)
        val fs = Regex("^ word=[^,]+,f=(\\d+)$", RegexOption.MULTILINE).findAll(text)
            .map { it.groupValues[1].toInt() }.toSet()
        assertEquals(setOf(3), fs, "word probabilities were not all the conservative value: $fs")
    }

    @Test fun theHeaderIsRecognisedAsCombined() {
        val file = write(emit(fiveSuccessors))
        assertTrue(
            CombinedInputOutput.isCombinedDictionary(file.absolutePath),
            "the header did not match, so the import would take the XML path: ${file.readLines().first()}",
        )
    }

    @Test fun theHeaderCarriesTheAttribution() {
        val header = emit(fiveSuccessors).lines().first()
        assertTrue("opensubtitles.org" in header, "no corpus attribution: $header")
        assertTrue("CC BY-SA" in header, "no licence: $header")
    }

    @Test fun roundTripsThroughReadCombinedDictionary() {
        val file = write(emit(fiveSuccessors, topK = 2))
        val dict = DictIO.readCombinedDictionary(file.absolutePath)
        val ja = dict.first { it.mWord == "ja" }
        assertEquals(listOf("jsem", "mam"), ja.bigrams.map { it.mWord }, "bigrams did not survive the round trip")
        assertTrue(
            ja.bigrams.first().mProbabilityInfo.mProbability > ja.bigrams.last().mProbabilityInfo.mProbability,
            "the ordering did not survive: ${ja.bigrams.map { it.mProbabilityInfo.mProbability }}",
        )
    }
}
