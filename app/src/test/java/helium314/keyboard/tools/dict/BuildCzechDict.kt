// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.tools.dict

import helium314.keyboard.latin.makedict.DictIO
import helium314.keyboard.latin.makedict.FormatSpec
import org.junit.Assume
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.nio.ByteBuffer
import kotlin.io.path.createTempDirectory
import kotlin.math.roundToLong
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Counts scaled to this many parts, so a `minUnigramCount` means the same whatever the corpus size. */
private const val SCALE = 1_000_000.0

/** A corpus file belongs to a half of the mix by what its name starts with. `fetch.sh` writes both. */
private const val SUBTITLES = "subtitles"
private const val WIKIPEDIA = "wikipedia"

/**
 * Builds `ngram_cs.combined` and `ngram_cs.dict` in [outDir] from the corpus files in [corpusDir].
 *
 * [mix] is `subtitles:wikipedia`, e.g. `3:1`. The two corpora differ enormously in size, so a ratio
 * of raw counts would mean whichever is larger, not whichever was asked for: each half is normalised
 * by its own token count first and then weighted. That also makes [minUnigramCount] a rate rather
 * than a count -- parts per million of the mixed corpus -- which keeps its meaning when the corpus
 * grows.
 *
 * [minFileCount] prunes each file's own counts before they are merged, which is what keeps a real
 * corpus inside a JVM heap. A word just under that floor in every file separately is lost; see
 * `Counting.count`.
 */
fun buildCzechDict(
    corpusDir: File,
    outDir: File,
    mix: String = "3:1",
    topK: Int = 8,
    minUnigramCount: Long = 2,
    unigramF: Int = 1,
    minFileCount: Long = 1,
    properNounRatio: Double = 0.2,
): File {
    val weights = mix.split(":").map { it.trim().toInt() }
    require(weights.size == 2) { "mix must be subtitles:wikipedia, got '$mix'" }
    val (subtitlesWeight, wikipediaWeight) = weights

    val files = corpusDir.listFiles()?.filter { it.isFile }.orEmpty().sortedBy { it.name }
    require(files.isNotEmpty()) { "no corpus files in ${corpusDir.absolutePath}" }

    files.firstOrNull { !it.name.startsWith(SUBTITLES) && !it.name.startsWith(WIKIPEDIA) }?.let {
        throw IllegalArgumentException(
            "${it.name} is in neither half of the mix: a corpus file's name has to start " +
                "with '$SUBTITLES' or '$WIKIPEDIA', or half the corpus would be counted silently"
        )
    }

    // A half is normalised as a whole, not file by file. A real corpus is counted in chunks to keep
    // it inside a heap, and a chunk is just another file with the same name prefix -- so normalising
    // per file would give a half that was split into ten chunks ten times the weight the mix asked
    // for. Each chunk is still pruned on its own before it is merged, which is what keeps the
    // enormous once-only tail out of memory.
    var merged = Counts(emptyMap(), emptyMap(), emptyMap())
    for ((prefix, weight) in listOf(SUBTITLES to subtitlesWeight, WIKIPEDIA to wikipediaWeight)) {
        if (weight == 0) continue
        var half = Counts(emptyMap(), emptyMap(), emptyMap())
        for (file in files.filter { it.name.startsWith(prefix) }) {
            val started = System.currentTimeMillis()
            val counts = file.bufferedReader().use { Counting.count(it.lineSequence(), minFileCount) }
            half = merge(half, counts)
            println(
                "counted ${file.name} in ${(System.currentTimeMillis() - started) / 1000}s" +
                    " -- ${half.unigrams.size} words, ${half.bigrams.size} first words in '$prefix' so far"
            )
        }
        merged = merge(merged, scale(half, weight))
    }

    val folded = Counting.dropAccentStrippedVariants(
        Counting.foldSentenceInitialCase(merged, properNounRatio)
    )

    outDir.mkdirs()
    val combined = File(outDir, "ngram_cs.combined")
    combined.bufferedWriter().use { CombinedEmitter.emit(folded, topK, minUnigramCount, unigramF, it) }
    val dict = File(outDir, "ngram_cs.dict")
    DictIO.writeBinaryDictionary(dict.absolutePath, DictIO.readCombinedDictionary(combined.absolutePath))
    return dict
}

/** Normalises one half's counts by its own token total and applies its weight in the mix. */
private fun scale(counts: Counts, weight: Int): Counts {
    val total = counts.unigrams.values.sum()
    if (total == 0L) return Counts(emptyMap(), emptyMap(), emptyMap())
    val factor = weight * SCALE / total
    fun scaled(n: Long) = (n * factor).roundToLong()
    return Counts(
        unigrams = counts.unigrams.mapValues { scaled(it.value) }.filterValues { it > 0 },
        bigrams = counts.bigrams
            .mapValues { (_, successors) -> successors.mapValues { scaled(it.value) }.filterValues { it > 0 } }
            .filterValues { it.isNotEmpty() },
        sentenceInitial = counts.sentenceInitial.mapValues { scaled(it.value) }.filterValues { it > 0 },
    )
}

private fun merge(a: Counts, b: Counts): Counts {
    val unigrams = HashMap(a.unigrams)
    b.unigrams.forEach { (word, n) -> unigrams.merge(word, n, Long::plus) }
    val sentenceInitial = HashMap(a.sentenceInitial)
    b.sentenceInitial.forEach { (word, n) -> sentenceInitial.merge(word, n, Long::plus) }
    val bigrams = HashMap<String, HashMap<String, Long>>()
    listOf(a.bigrams, b.bigrams).forEach { source ->
        source.forEach { (first, successors) ->
            val target = bigrams.getOrPut(first) { HashMap() }
            successors.forEach { (second, n) -> target.merge(second, n, Long::plus) }
        }
    }
    return Counts(unigrams, bigrams, sentenceInitial)
}

/** Robolectric because `writeBinaryDictionary` logs. */
@RunWith(RobolectricTestRunner::class)
class BuildCzechDictTest {

    @Test fun buildsADictFromATinyCorpusFixture() {
        val out = createTempDirectory("ngram-build").toFile().also { it.deleteOnExit() }
        val dict = buildCzechDict(File("src/test/resources/czech-corpus-fixture"), out, mix = "3:1", topK = 4)

        assertTrue(dict.length() > 0, "nothing was written")
        val bytes = dict.readBytes()
        assertEquals(
            FormatSpec.MAGIC_NUMBER, ByteBuffer.wrap(bytes, 0, 4).int,
            "not a binary dictionary",
        )
        assertEquals(
            FormatSpec.VERSION202,
            ((bytes[4].toInt() and 0xff) shl 8) or (bytes[5].toInt() and 0xff),
            "not version 202, which is the only single-file format the keyboard reads",
        )
        // The installer takes the dictionary's *type* from this id string, and the type is what
        // puts the file beside the main dictionary rather than over it. Read from the bytes because
        // DictionaryInfoUtils.getDictionaryFileHeaderOrNull goes through JNI, which Robolectric has not got.
        val head = bytes.copyOf(minOf(512, bytes.size))
            .filter { it != 0.toByte() }.toByteArray()
            .toString(Charsets.ISO_8859_1)
        assertTrue("${CombinedEmitter.TYPE}:cs" in head, "the header does not declare the type: $head")
    }

    @Test fun theFixtureDropsAnUnaccentedVariant() {
        // "Mam to tady" is in the fixture once, "Mám to tady" more often: the unaccented form must
        // not reach the dictionary, or the keyboard would stop correcting it.
        val out = createTempDirectory("ngram-variant").toFile().also { it.deleteOnExit() }
        buildCzechDict(File("src/test/resources/czech-corpus-fixture"), out, topK = 4)
        val combined = File(out, "ngram_cs.combined").readText()
        assertTrue(" word=mám,f=" in combined, "the accented form went missing:\n$combined")
        assertTrue(" word=mam,f=" !in combined, "the unaccented variant survived:\n$combined")
    }

    /**
     * A real corpus does not fit in a heap, so it is counted in chunks -- and a chunk is just
     * another file whose name starts with the same word. Splitting a half into chunks must not
     * change what comes out: if each file were normalised on its own, ten chunks of subtitles would
     * carry ten times the weight the mix asked for.
     */
    @Test fun chunkingAHalfDoesNotChangeTheResult() {
        val first = "ja nevim co mam delat\nja nevim kam jit\n"
        val second = "co to ma byt\nco to tady je\n"
        val wiki = "praha je hlavni mesto\npraha lezi na vltave\n"

        val whole = createTempDirectory("corpus-whole").toFile()
        File(whole, "subtitles.txt").writeText(first + second)
        File(whole, "wikipedia.txt").writeText(wiki)

        val chunked = createTempDirectory("corpus-chunked").toFile()
        File(chunked, "subtitles-00.txt").writeText(first)
        File(chunked, "subtitles-01.txt").writeText(second)
        File(chunked, "wikipedia.txt").writeText(wiki)

        fun emitted(corpus: File): String {
            val out = createTempDirectory("out").toFile()
            buildCzechDict(corpus, out, mix = "1:1", topK = 4)
            // Drop the header: it carries the build's own date.
            return File(out, "ngram_cs.combined").readText().lines().drop(1).joinToString("\n")
        }

        assertEquals(
            emitted(whole), emitted(chunked),
            "splitting the subtitles half into chunks changed that half's weight in the mix",
        )
    }

    /**
     * The real build. Skipped unless a corpus directory is named, so the ordinary suite stays green:
     *
     * `./gradlew :app:testInstrumentedUnitTest --tests '*BuildCzechDict*' -Dcorpus.dir=... -Dout.dir=...`
     */
    @Test fun buildsTheRealDictionary() {
        val corpus = System.getProperty("corpus.dir")
        Assume.assumeNotNull(corpus)
        val out = System.getProperty("out.dir") ?: error("-Dout.dir is required with -Dcorpus.dir")
        val dict = buildCzechDict(
            corpusDir = File(corpus),
            outDir = File(out),
            mix = System.getProperty("mix") ?: "3:1",
            topK = System.getProperty("top.k")?.toInt() ?: 8,
            minUnigramCount = System.getProperty("min.unigram.count")?.toLong() ?: 2,
            unigramF = System.getProperty("unigram.f")?.toInt() ?: 1,
            minFileCount = System.getProperty("min.file.count")?.toLong() ?: 1,
        )
        println("wrote ${dict.absolutePath}, ${dict.length()} bytes")
        assertTrue(dict.length() > 0)
    }
}
