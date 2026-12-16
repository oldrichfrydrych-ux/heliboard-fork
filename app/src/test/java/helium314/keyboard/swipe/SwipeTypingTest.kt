// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.swipe

import helium314.keyboard.keyboard.Key
import helium314.keyboard.keyboard.Keyboard
import helium314.keyboard.latin.NgramContext
import org.mockito.Mockito
import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertNull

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
}
