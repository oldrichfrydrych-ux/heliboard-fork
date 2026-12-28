// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.swipe

import helium314.keyboard.keyboard.Key
import helium314.keyboard.keyboard.Keyboard
import org.mockito.Mockito
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * The decoder behind the engine interface.
 *
 * The interface is what lets the native library stay engine 1 with priority, and this one be engine
 * 2 — so a user who sideloaded the blob loses nothing and a user who did not gets gesture typing at
 * all. The index arrives as a function because it is built on a background thread and is **null
 * until it is ready**: that null is how "not built yet" reaches a gesture, and the answer to it is
 * silence, not a wait and not a crash.
 */
class BuiltInSwipeEngineTest {
    private val index = WordIndex(listOf(
        IndexedWord("hey", 0.9f), IndexedWord("hoy", 0.5f), IndexedWord("he", 0.4f),
    ))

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

    /** h e y in a row, ten wide. A fresh instance per test, so the key map cache cannot leak
     *  between them. */
    private fun board(): Keyboard {
        // The keys are built before the keyboard's own stubbing starts: stubbing a mock inside an
        // unfinished `when(...)` is what Mockito calls unfinished stubbing, and it fails the test
        // that comes after rather than this one.
        val keys = listOf(key(0, "h"), key(10, "e"), key(20, "y"))
        val keyboard = Mockito.mock(Keyboard::class.java)
        Mockito.`when`(keyboard.sortedKeys).thenReturn(keys)
        return keyboard
    }

    private fun trace(word: String, keyboard: Keyboard): List<SwipePoint> =
        SwipeScorer.idealPath(word, KeyboardKeyMap.of(keyboard))!!

    @Test fun aGestureThroughAWordsKeysDecodesToThatWord() {
        val keyboard = board()
        val engine = BuiltInSwipeEngine { index }
        assertEquals("hey", engine.decode(trace("hey", keyboard), keyboard, 3).first().word)
    }

    /** Read per gesture, so the setting holds at once and without building the index again. */
    @Test fun anOffensiveWordIsOfferedOnlyWhileTheUserDoesNotBlockThem() {
        val keyboard = board()
        var block = true
        val rude = WordIndex(listOf(
            IndexedWord("hey", 0.9f, offensive = true), IndexedWord("hoy", 0.5f), IndexedWord("he", 0.4f),
        ))
        val engine = BuiltInSwipeEngine({ block }) { rude }
        fun words(max: Int) = engine.decode(trace("hey", keyboard), keyboard, max).map { it.word }

        assertTrue("hey" !in words(3))
        // It must not take a place either: the next best word still comes.
        assertTrue(words(1).isNotEmpty(), "the blocked word used up the only place")
        block = false
        assertEquals("hey", words(3).first())
    }

    @Test fun atMostTheRequestedNumberOfCandidatesComeBack() {
        val keyboard = board()
        val engine = BuiltInSwipeEngine { index }
        assertTrue(engine.decode(trace("hey", keyboard), keyboard, 2).size <= 2)
    }

    /** Review Focus: a tap is not a gesture. */
    @Test fun aTapDecodesToNothing() {
        val keyboard = board()
        val engine = BuiltInSwipeEngine { index }
        assertTrue(engine.decode(listOf(SwipePoint(5f, 5f, 0)), keyboard, 3).isEmpty())
    }

    /** Review Focus 2: the index is built on a background thread and is null until it is there. */
    @Test fun noIndexYetDecodesToNothing() {
        val keyboard = board()
        assertTrue(BuiltInSwipeEngine { null }.decode(trace("hey", keyboard), keyboard, 3).isEmpty())
    }

    /** Review Focus 5: a dictionary with nothing indexable in it. */
    @Test fun anEmptyIndexDecodesToNothing() {
        val keyboard = board()
        val engine = BuiltInSwipeEngine { WordIndex.EMPTY }
        assertTrue(engine.decode(trace("hey", keyboard), keyboard, 3).isEmpty())
    }

    /**
     * The placeholder-regex lesson: a feature that throws where the keyboard cannot catch it is a
     * keyboard that dies on a keystroke. `Throwable`, not `Exception`, because a class-init failure
     * and `OutOfMemoryError` are neither.
     */
    @Test fun anIndexSourceThatThrowsDecodesToNothing() {
        val keyboard = board()
        val engine = BuiltInSwipeEngine { throw OutOfMemoryError("index too big") }
        assertTrue(engine.decode(trace("hey", keyboard), keyboard, 3).isEmpty())
    }

    /**
     * One decoder per index, not per gesture. The decoder owns the letter buckets and the cached
     * ideal path lengths — the two things that took the gate walk from 1 305 µs to 867 µs on the
     * phone — and rebuilding it per gesture would throw both away every time.
     */
    @Test fun oneDecoderServesEveryGestureOnTheSameIndex() {
        val engine = BuiltInSwipeEngine { index }
        assertSame(engine.decoderFor(index), engine.decoderFor(index))
    }

    @Test fun aNewIndexGetsANewDecoder() {
        val engine = BuiltInSwipeEngine { index }
        val other = WordIndex(listOf(IndexedWord("yes", 0.5f)))
        assertTrue(engine.decoderFor(index) !== engine.decoderFor(other))
    }
}
