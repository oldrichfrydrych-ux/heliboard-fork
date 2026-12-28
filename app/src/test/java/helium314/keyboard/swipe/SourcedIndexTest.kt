// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.swipe

import java.io.DataOutputStream
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The stored index: which dictionaries a word came from and how frequent each says it is, with the
 * prior computed on load rather than written down.
 */
class SourcedIndexTest {
    private val fingerprint = "cs:abc123,en:def456"
    private val formula = WordPrior.LOG_RANK

    private val cs = SourceWords("cs", listOf("ano" to 200, "no" to 100, "česky" to 10))
    private val en = SourceWords("en", listOf("yes" to 90, "no" to 90, "rare" to 3))

    private fun temp() = File.createTempFile("index", ".bin").apply { deleteOnExit() }
    private fun WordIndex.of(word: String) = words.single { it.word == word }

    @Test fun aWordTakesTheHigherOfItsPriorsAndKeepsBothLanguages() {
        val index = SourcedIndex.of(listOf(cs, en), formula, cap = 100).index(formula)
        assertEquals(1f, index.of("no").prior) // shares first place in English, second in Czech
        assertEquals(listOf("cs", "en"), index.languagesOf(index.of("no")))
        assertEquals(listOf("cs"), index.languagesOf(index.of("česky")))
    }

    @Test fun eachDictionaryIsRankedOnItsOwnScale() {
        val index = SourcedIndex.of(listOf(cs, en), formula, cap = 100).index(formula)
        assertEquals(index.of("ano").prior, index.of("yes").prior)
    }

    @Test fun twoDictionariesOfOneLanguageShareIt() {
        val more = SourceWords("cs", listOf("ano" to 5, "nový" to 5))
        val index = SourcedIndex.of(listOf(cs, more), formula, cap = 100).index(formula)
        assertEquals(listOf("cs"), index.languagesOf(index.of("ano")))
        assertEquals(listOf("cs"), index.languagesOf(index.of("nový")))
    }

    @Test fun theCapKeepsTheHighestPriorsAndDoesNotMoveThem() {
        val whole = SourcedIndex.of(listOf(cs, en), formula, cap = 100).index(formula)
        val cut = SourcedIndex.of(listOf(cs, en), formula, cap = 3).index(formula)
        assertEquals(3, cut.words.size)
        assertEquals(whole.words.take(3), cut.words)
    }

    /** One stored file answers for every formula: that is why facts are stored and not a prior. */
    @Test fun oneStoredIndexGivesEveryFormula() {
        val stored = SourcedIndex.of(listOf(cs, en), formula, cap = 100)
        for (other in WordPrior.entries) {
            assertEquals(
                SourcedIndex.of(listOf(cs, en), other, cap = 100).index(other).words,
                stored.index(other).words, other.name,
            )
        }
    }

    @Test fun itRoundTripsThroughAFile() {
        val stored = SourcedIndex.of(listOf(cs, en), formula, cap = 100)
        val file = temp()
        stored.write(file, fingerprint)
        val back = assertNotNull(SourcedIndex.read(file, fingerprint))
        for (each in WordPrior.entries) assertEquals(stored.index(each).words, back.index(each).words)
        assertEquals(listOf("cs", "en"), back.index(formula).let { it.languagesOf(it.of("no")) })
    }

    /** Marked, not dropped, so that changing the setting needs no new walk. */
    @Test fun anOffensiveWordKeepsItsMarkThroughAFile() {
        val rude = SourceWords("cs", listOf("ano" to 200, "vole" to 100), offensive = setOf("vole"))
        val file = temp()
        SourcedIndex.of(listOf(rude), formula, cap = 100).write(file, fingerprint)
        val index = assertNotNull(SourcedIndex.read(file, fingerprint)).index(formula)
        assertTrue(index.of("vole").offensive)
        assertFalse(index.of("ano").offensive)
    }

    /** As when tapping, where each dictionary answers for itself: one that does not mind is enough. */
    @Test fun aWordOnlyOneOfTwoDictionariesMarksIsNotOffensive() {
        val index = SourcedIndex.of(listOf(
            SourceWords("cs", listOf("prd" to 50, "kop" to 60), offensive = setOf("prd")),
            SourceWords("en", listOf("prd" to 20)),
        ), formula, cap = 100).index(formula)
        assertFalse(index.of("prd").offensive)
    }

    @Test fun aLearnedWordTheDictionaryMarksStaysMarked() {
        val base = WordIndex(listOf(IndexedWord("vole", 0.5f, offensive = true)))
        assertTrue(base.withLearned(listOf("vole", "mum")).of("vole").offensive)
    }

    @Test fun aFrequencyPastWhatADictionaryCanHoldIsClampedRatherThanWrapped() {
        val file = temp()
        SourcedIndex.of(listOf(SourceWords("cs", listOf("a1" to 300, "b1" to 255, "c1" to 200))), formula, 9)
            .write(file, fingerprint)
        val index = assertNotNull(SourcedIndex.read(file, fingerprint)).index(WordPrior.FREQUENCY)
        assertEquals(1f, index.of("a1").prior)
        assertTrue(index.of("c1").prior < 1f)
    }

    /** What an update finds on the phone: a file from before frequencies were stored. */
    @Test fun aVersionOneFileReadsAsNoIndex() {
        val file = temp()
        DataOutputStream(file.outputStream()).use {
            it.writeInt(0x53574950); it.writeInt(1); it.writeUTF(fingerprint)
            it.writeInt(1); it.writeUTF("hello"); it.writeFloat(0.9f)
        }
        assertNull(SourcedIndex.read(file, fingerprint))
    }

    @Test fun missingJunkStaleAndTruncatedFilesReadAsNoIndex() {
        assertNull(SourcedIndex.read(File("nope.bin"), fingerprint))
        assertNull(SourcedIndex.read(temp().apply { writeText("not an index") }, fingerprint))
        val file = temp()
        SourcedIndex.of(listOf(cs, en), formula, cap = 100).write(file, fingerprint)
        assertNull(SourcedIndex.read(file, "cs:999999"))
        file.writeBytes(file.readBytes().let { it.copyOf(it.size - 3) })
        assertNull(SourcedIndex.read(file, fingerprint))
    }

    /** And from before offensive words were kept: it lacks them, so it has to be built again. */
    @Test fun aVersionTwoFileReadsAsNoIndex() {
        val file = temp()
        DataOutputStream(file.outputStream()).use {
            it.writeInt(0x53574950); it.writeInt(2); it.writeUTF(fingerprint)
            it.writeByte(1); it.writeUTF("cs"); repeat(256) { _ -> it.writeInt(0) }
            it.writeInt(1); it.writeUTF("hello"); it.writeByte(1); it.writeByte(0); it.writeByte(9)
            it.writeByte(0)
        }
        assertNull(SourcedIndex.read(file, fingerprint))
    }

    /** An oversized allocation is an `Error`, not an `Exception`, and once killed the keyboard. */
    @Test fun aCorruptSizeReadsAsNoIndex() {
        val file = temp()
        DataOutputStream(file.outputStream()).use {
            it.writeInt(0x53574950); it.writeInt(3); it.writeUTF(fingerprint)
            it.writeByte(0); it.writeInt(Int.MAX_VALUE)
        }
        assertNull(SourcedIndex.read(file, fingerprint))
    }

    /** The next-word dictionary sits among the indexed ones with every word at frequency 1. */
    @Test fun theNextWordDictionaryAddsNoWords() {
        assertTrue(!IndexBuilder.shouldIndex("nevím", 1, isNotAWord = false, scriptHasCases = true))
    }

    /** What a word at rank 1 000 of the largest dictionary gets, for words only the user has. */
    @Test fun theLearnedPriorIsRankOneThousandOfTheLargestDictionary() {
        val large = SourceWords("cs", (1..3000).map { "w$it" to if (it < 1000) 200 else if (it == 1000) 150 else 50 })
        val small = SourceWords("en", listOf("yes" to 10))
        val index = SourcedIndex.of(listOf(small, large), WordPrior.FREQUENCY, 9999).index(WordPrior.FREQUENCY)
        assertEquals(0.75f, index.learnedPrior)
    }

    @Test fun aDictionaryShorterThanThatGivesItsRarestWordsPrior() {
        assertEquals(0.05f, SourcedIndex.of(listOf(cs), WordPrior.FREQUENCY, 9).index(WordPrior.FREQUENCY).learnedPrior)
    }

    /** Which words survive the cap must not depend on the order they were walked in. */
    @Test fun theSameTiedWordsSurviveTheCapInAnyOrder() {
        val words = (1..100).map { "w%03d".format(it) to 7 }
        fun kept(of: List<Pair<String, Int>>) =
            SourcedIndex.of(listOf(SourceWords("cs", of)), formula, cap = 10).words
        assertEquals(kept(words), kept(words.reversed()))
        assertEquals(10, kept(words).size)
    }

    /** The cap is on the index and not on each dictionary: two must not make one twice its size. */
    @Test fun twoDictionariesShareOneCap() {
        val two = listOf("cs", "en").map { l -> SourceWords(l, (1..8).map { "$l$it" to 100 - it }) }
        assertEquals(10, SourcedIndex.of(two, formula, cap = 10).words.size)
    }
}
