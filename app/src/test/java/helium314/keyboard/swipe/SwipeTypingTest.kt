// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.swipe

import helium314.keyboard.keyboard.Key
import helium314.keyboard.keyboard.Keyboard
import helium314.keyboard.latin.NgramContext
import helium314.keyboard.latin.common.ComposedData
import helium314.keyboard.latin.common.InputPointers
import org.mockito.Mockito
import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The seam between a gesture and whatever decodes it.
 *
 * Everything interesting here is about **failing quietly**. `SwipeTyping` is called from the
 * batch-input path inside the IME, and an engine behind it may be this fork's decoder, a sideloaded
 * native library, or the fork's own native policy — none of which can be trusted not to die. The
 * requirement is that a dead engine costs the user their gesture suggestions and nothing else.
 */
class SwipeTypingTest {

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

    /** h e y in a row, ten wide. */
    private fun board(): Keyboard {
        // The keys are built before the keyboard's own stubbing starts: stubbing a mock inside an
        // unfinished `when(...)` is what Mockito calls unfinished stubbing, and it fails the test
        // that comes after rather than this one.
        val keys = listOf(key(0, "h"), key(10, "e"), key(20, "y"))
        val keyboard = Mockito.mock(Keyboard::class.java)
        Mockito.`when`(keyboard.sortedKeys).thenReturn(keys)
        return keyboard
    }

    /**
     * The crash gate, and it has to catch `Throwable` rather than `Exception`.
     *
     * The IME's own net one level up is `catch (Exception)`, so an `OutOfMemoryError` or a
     * class-initialisation failure inside the engine — both of which a native decoder can produce —
     * killed the keyboard instead of degrading to "no gesture suggestions".
     */
    @Test fun anEngineThatThrowsAnErrorOffersNothingRatherThanKillingTheKeyboard() {
        val exploding = object : SwipeEngine {
            override fun decode(points: List<SwipePoint>, keyboard: Keyboard, max: Int): List<SwipeCandidate> =
                throw OutOfMemoryError("not today")
        }
        assertNull(
            SwipeTyping.resultsWith(
                exploding,
                listOf(SwipePoint(5f, 5f, 0), SwipePoint(25f, 5f, 50)),
                board(),
                NgramContext.EMPTY_PREV_WORDS_INFO,
                Locale.forLanguageTag("cs"),
            )
        )
    }
    /** A decoder that answers with fixed words and records what it was asked for. */
    private class Fake(private val answers: List<SwipeCandidate>) : SwipeEngine {
        var askedFor = -1
        override fun decode(points: List<SwipePoint>, keyboard: Keyboard, max: Int): List<SwipeCandidate> {
            askedFor = max
            return answers
        }
    }

    private val points = listOf(SwipePoint(5f, 5f, 0), SwipePoint(25f, 5f, 50))
    private val cs = Locale.forLanguageTag("cs")

    /**
     * The regression this feature is one edit away from, for ever.
     *
     * Before F3 the decoder was asked for `CAPACITY` and returned `CAPACITY`, so re-ranking could
     * only reshuffle three already-plausible words and could never surface the right word sitting
     * fourth. Putting the truncation back before the re-rank turns the whole feature into a no-op
     * that still passes every other test here.
     */
    @Test fun theDecoderIsAskedForMoreCandidatesThanTheStripShows() {
        val fake = Fake(listOf(SwipeCandidate("hey", 0.9f)))

        SwipeTyping.resultsWith(fake, points, board(), NgramContext.EMPTY_PREV_WORDS_INFO, cs)

        assertEquals(SwipeSuggestions.DECODE_WIDTH, fake.askedFor)
        assertTrue(
            SwipeSuggestions.DECODE_WIDTH > SwipeSuggestions.CAPACITY,
            "the decoder must be asked for more than the strip shows, or there is nothing to re-rank",
        )
    }

    /**
     * The assignment's promise: *bez kontextu musí být výsledek stejný jako dnes*.
     *
     * Asserted on the words **and the scores**, because the scores go downstream into
     * `SuggestedWordInfo` and an ordering-only check would pass even if every number had moved.
     */
    @Test fun withoutContextTheWordsAndTheScoresAreUnchanged() {
        val answers = listOf(
            SwipeCandidate("hey", 0.92f),
            SwipeCandidate("hello", 0.90f),
            SwipeCandidate("he", 0.55f),
        )
        fun run(probability: Int) = SwipeTyping.resultsWith(
            Fake(answers), points, board(), NgramContext.EMPTY_PREV_WORDS_INFO, cs,
        ) { listOf(LanguageAnswer(cs, 1f, probability, 0f)) }?.map { it.word to it.score }

        val before = run(-1)
        // A lookup that would reorder everything if the empty context did not stop it first.
        val after = run(255)

        assertEquals(before, after, "an empty context still changed the result")
    }

    /** What the recording screen depends on: one call per stroke, with the whole stroke, even when
     *  another engine answered it. */
    @Test fun aFinishedGestureIsReportedOnceAndAnUnfinishedOneNever() {
        val keyboard = board()
        val pointers = InputPointers(4)
        pointers.addPointerAt(0, 5, 5, 0, 0)
        pointers.addPointerAt(1, 25, 5, 0, 50)
        val gesture = ComposedData(pointers, true, "")
        val seen = ArrayList<List<SwipePoint>>()
        SwipeTyping.onGestureFinished = { points, on -> if (on === keyboard) seen.add(points) }
        try {
            for (finished in listOf(false, false, true)) SwipeTyping.resultsFor(
                gesture, keyboard, NgramContext.EMPTY_PREV_WORDS_INFO, cs, nativeAnswered = true, finished = finished,
            )
        } finally {
            SwipeTyping.onGestureFinished = null
        }
        assertEquals(listOf(points), seen)
    }
}
