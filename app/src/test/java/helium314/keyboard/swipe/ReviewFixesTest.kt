// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.swipe

import helium314.keyboard.keyboard.Key
import helium314.keyboard.keyboard.Keyboard
import org.mockito.Mockito
import java.io.File
import java.util.concurrent.Executor
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertNotSame
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * Each of these reproduces a defect the whole-branch review found. One test per finding, named for
 * what goes wrong rather than for the code that was changed.
 */
class ReviewFixesTest {

    private val now = Executor { it.run() }
    private val never = Executor { }

    private class FakeDictionaries(var files: List<File>, var wordsEach: Int = 1) : DictionarySource {
        var walks = 0
        var fail = false
        override fun files(): List<File> {
            listed++
            return files
        }
        override fun wordsFrom(file: File): List<IndexedWord> {
            walks++
            if (fail) throw IllegalStateException("the walk failed")
            return (1..wordsEach).map { IndexedWord("${file.nameWithoutExtension}$it", 1f / it) }
        }
        var listed = 0
    }

    private fun dict(name: String): File =
        File.createTempFile(name, ".dict").apply { deleteOnExit(); writeText(name) }

    private fun cache(): File =
        File.createTempFile("swipe-index", ".bin").apply { delete(); deleteOnExit() }

    /**
     * Finding 1, critical. The cap was applied **per dictionary** and `merge` never re-capped, so
     * the spec's own designed-for case — "Czech and English from one vocabulary" — produced an
     * index twice the size the 50 ms budget was measured against. The recall cost of lowering the
     * cap to 100 000 was paid for a budget the shipped configuration would not have met.
     */
    @Test fun twoDictionariesDoNotProduceAnIndexTwiceTheCap() {
        val merged = IndexBuilder.merge(
            listOf(
                (1..8).map { IndexedWord("cs$it", 1f / it) },
                (1..8).map { IndexedWord("en$it", 1f / it) },
            ),
            cap = 10,
        )
        assertEquals(10, merged.words.size)
        // And it keeps the most probable, not the first ones it happened to see.
        assertTrue(merged.words.first().prior >= merged.words.last().prior)
    }

    @Test fun mergeKeepsEverythingWhenItFitsTheCap() {
        val merged = IndexBuilder.merge(listOf(listOf(IndexedWord("a", 1f))), cap = 10)
        assertEquals(1, merged.words.size)
    }

    /**
     * Finding 4, important. `refresh()` computed the fingerprint — a directory listing, a `stat`
     * per dictionary and a SHA-256 provider lookup — on the **caller's** thread, and the caller is
     * `LatinIME.onCreate` on the main thread. The Task 2 ruling claimed all I/O was on the
     * executor; it was not.
     */
    @Test fun refreshTouchesNoFilesOnTheCallersThread() {
        val source = FakeDictionaries(listOf(dict("main_cs")))
        SwipeIndexService(source, cache(), never).refresh()
        assertEquals(0, source.listed, "the dictionaries were listed on the calling thread")
    }

    /**
     * Finding 6, important. A failed walk returned an empty list, indistinguishable from a
     * genuinely empty dictionary — and the empty index was then written to the cache **under the
     * real dictionaries' fingerprint**. Every later start read it back, matched the fingerprint,
     * and never tried again: gesture typing silently dead until the dictionary is re-imported.
     */
    @Test fun aFailedWalkIsNotCachedSoTheNextStartTriesAgain() {
        val source = FakeDictionaries(listOf(dict("main_cs")))
        source.fail = true
        val cacheFile = cache()
        SwipeIndexService(source, cacheFile, now).refresh()

        source.fail = false
        val walksBefore = source.walks
        SwipeIndexService(source, cacheFile, now).refresh()
        assertTrue(source.walks > walksBefore, "the failure was cached and never retried")
    }

    @Test fun aSuccessfulBuildIsStillCached() {
        val source = FakeDictionaries(listOf(dict("main_cs")))
        val cacheFile = cache()
        SwipeIndexService(source, cacheFile, now).refresh()
        val walksBefore = source.walks
        SwipeIndexService(source, cacheFile, now).refresh()
        assertEquals(walksBefore, source.walks, "a good build was not cached")
    }

    /**
     * Finding 3, important. The decoder — and with it the letter buckets for a hundred thousand
     * words — was built lazily inside `decode`, on the batch-input thread, during the user's first
     * swipe after the index appeared. That is the thread with the 50 ms budget.
     */
    @Test fun theIndexIsHandedOverReadyToDecode() {
        val source = FakeDictionaries(listOf(dict("main_cs")), wordsEach = 4)
        var warmed: WordIndex? = null
        SwipeIndexService(source, cache(), now, onIndex = { warmed = it }).refresh()
        assertNotNull(warmed, "nothing was given the chance to prepare the index off-thread")
        assertEquals(4, warmed.words.size)
    }

    // ------- finding 2: the key map must keep its identity across shift variants -------

    private fun key(x: Int, label: String): Key {
        val key = Mockito.mock(Key::class.java)
        Mockito.`when`(key.x).thenReturn(x)
        Mockito.`when`(key.y).thenReturn(0)
        Mockito.`when`(key.width).thenReturn(10)
        Mockito.`when`(key.height).thenReturn(10)
        Mockito.`when`(key.label).thenReturn(label)
        Mockito.`when`(key.popupKeys).thenReturn(null)
        return key
    }

    private fun board(vararg labels: Pair<Int, String>): Keyboard {
        val keys = labels.map { key(it.first, it.second) }
        val keyboard = Mockito.mock(Keyboard::class.java)
        Mockito.`when`(keyboard.sortedKeys).thenReturn(keys)
        return keyboard
    }

    /**
     * Finding 2, important, and the one that invalidated a measurement. `KeyboardLayoutSet` caches
     * a **separate `Keyboard` instance per element**, and `ALPHABET`,
     * `ALPHABET_AUTOMATIC_SHIFTED` and `ALPHABET_MANUAL_SHIFTED` are different elements that all
     * allow gestures. So the instance alternates on every auto-capitalised sentence start — and the
     * measurement that justified caching the ideal path lengths was taken on a fixture deliberately
     * grouped by layout, where it never alternates. A miss costs more than the gate it replaces, so
     * on a real keyboard the cache was a regression, not a gain.
     *
     * The geometry of the shift variants is identical, so keeping the previous key map when the
     * geometry matches makes the identity stable and every cached length still valid.
     */
    @Test fun anIdenticalLayoutKeepsTheSameKeyMapAcrossKeyboardInstances() {
        val lower = board(0 to "h", 10 to "e", 20 to "y")
        val shifted = board(0 to "h", 10 to "e", 20 to "y")
        val first = KeyboardKeyMap.of(lower)
        assertSame(first, KeyboardKeyMap.of(shifted), "a shift variant threw away the key map")
        assertSame(first, KeyboardKeyMap.of(lower), "and switching back threw it away again")
    }

    @Test fun aGenuinelyDifferentLayoutStillGetsItsOwnKeyMap() {
        val narrow = board(0 to "h", 10 to "e", 20 to "y")
        val moved = board(0 to "h", 30 to "e", 60 to "y")
        val first = KeyboardKeyMap.of(narrow)
        val second = KeyboardKeyMap.of(moved)
        assertNotSame(first, second)
        assertEquals(35f, second.centreOf('e')?.first)
    }

    /**
     * Finding 7, important. The plan required the engine call to be wrapped in `catch (Throwable)`;
     * it was not, and the IME's own net one level up is `catch (Exception)`. So an
     * `OutOfMemoryError` or a class-initialisation failure in the conversion killed the keyboard
     * instead of degrading to "no gesture suggestions".
     */
    @Test fun anEngineThatThrowsAnErrorOffersNothingRatherThanKillingTheKeyboard() {
        val exploding = object : SwipeEngine {
            override fun decode(points: List<SwipePoint>, keyboard: Keyboard, max: Int): List<SwipeCandidate> =
                throw OutOfMemoryError("not today")
        }
        assertNull(
            SwipeTyping.resultsWith(
                exploding, listOf(SwipePoint(5f, 5f, 0), SwipePoint(25f, 5f, 50)),
                board(0 to "h", 10 to "e", 20 to "y"),
                helium314.keyboard.latin.NgramContext.EMPTY_PREV_WORDS_INFO,
                java.util.Locale.forLanguageTag("cs"),
            )
        )
    }

    /**
     * Finding 8, important. The Task 4 ruling claimed a bad decode would be "rejected by the gates
     * or the strip's threshold". It cannot be: a decoder score maps to `0..1_000_000` and the
     * strip drops only what is below `-2_000_000_000`, so **nothing a swipe produces is ever
     * suppressed**. A scribble whose two ends happen to sit near some word's first and last keys
     * inserts that word. The decoder needs a floor of its own.
     */
    @Test fun aCandidateBelowTheMinimumScoreIsNotOffered() {
        val map = KeyMap(listOf(
            KeyRect(0, 0, 10, 10) to listOf("h"),
            KeyRect(10, 0, 10, 10) to listOf("e"),
            KeyRect(20, 0, 10, 10) to listOf("y"),
        ))
        val index = WordIndex(listOf(IndexedWord("hey", 0.5f)))
        val path = SwipeScorer.idealPath("hey", map)!!
        val scored = SwipeDecoder(index).decode(path, map).first().score

        val demanding = PruneTuning(minimumScore = scored + 0.01f)
        assertTrue(SwipeDecoder(index, tuning = demanding).decode(path, map).isEmpty())
        val lenient = PruneTuning(minimumScore = scored - 0.01f)
        assertFalse(SwipeDecoder(index, tuning = lenient).decode(path, map).isEmpty())
    }
}
