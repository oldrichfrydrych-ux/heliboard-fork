// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.inputlogic

import android.os.Looper
import android.text.InputType
import android.view.inputmethod.EditorInfo
import androidx.core.content.edit
import helium314.keyboard.ShadowInputMethodManager2
import helium314.keyboard.ShadowInputMethodService
import helium314.keyboard.ShadowInputMethodService.Companion.selectionEnd
import helium314.keyboard.ShadowInputMethodService.Companion.selectionStart
import helium314.keyboard.ShadowLocaleManagerCompat
import helium314.keyboard.event.Event
import helium314.keyboard.expander.ExpanderShadowKeyboardSwitcher
import helium314.keyboard.latin.LatinIME
import helium314.keyboard.latin.common.Constants
import helium314.keyboard.compat.CompatBreakIterator
import helium314.keyboard.latin.utils.prefs
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * What the main thread waits for while the user types.
 *
 * Measured on the phone on 2026-12-31: two thirds of the late frames were the main thread waiting,
 * first for the app to say what is around the cursor and then for the dictionaries. Nothing here
 * shadows `Handler`, unlike the other tests that type, because which thread does what is the point.
 */
@RunWith(RobolectricTestRunner::class)
@Config(shadows = [
    ShadowLocaleManagerCompat::class,
    ShadowInputMethodManager2::class,
    ShadowInputMethodService::class,
    ExpanderShadowKeyboardSwitcher::class,
])
class SuggestionUpdateTest {
    private val latinIME = Robolectric.setupService(LatinIME::class.java)
    private val inputLogic = LatinIME::class.java.getDeclaredField("mInputLogic")
        .apply { isAccessible = true }.get(latinIME) as InputLogic
    private val worker = InputLogic::class.java.getDeclaredField("mInputLogicHandler")
        .apply { isAccessible = true }.get(inputLogic) as InputLogicHandler
    private val shown get() = inputLogic.mSuggestedWords.typedWordInfo?.word
    private val dictionaries = CountDownLatch(1)

    @BeforeTest fun setUp() {
        ShadowInputMethodService.reset()
        // without the flag a space commits the word as it is and never comes near the suggestions
        ShadowInputMethodService.currentInputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_AUTO_CORRECT
        latinIME.prefs().edit { clear() }
        field("")
    }

    @AfterTest fun tearDown() = dictionaries.countDown()

    @Test fun `the keyboard goes on while the dictionaries work`() {
        type("he")
        stallTheDictionaries()

        letTheUpdateStart()

        assertTrue(latinIME.mHandler.hasPendingUpdateSuggestions(), "the main thread waited for them")
        finishTheDictionaries()
        assertEquals("he", shown, "the suggestions were never shown")
        assertFalse(latinIME.mHandler.hasPendingUpdateSuggestions())
    }

    @Test fun `suggestions for a word that has changed since are dropped`() {
        type("he")
        stallTheDictionaries()
        letTheUpdateStart()

        type("l")
        finishTheDictionaries()

        assertFalse(shown == "he", "stale suggestions were shown")
        letTheUpdateStart()
        finishTheDictionaries()
        assertEquals("hel", shown)
    }

    /** Space commits what the dictionaries say about the whole word, however fast it comes. */
    @Test fun `a space settles an update that is under way`() {
        type("he")
        stallTheDictionaries()
        letTheUpdateStart()
        dictionaries.countDown()

        type(" ")

        assertEquals("he ", ShadowInputMethodService.text)
        letTheUpdateStart()
        finishTheDictionaries()
        assertFalse(shown == "he", "the word is committed and its suggestions came back")
    }

    @Test fun `a space does not ask again for what is already being worked out`() {
        type("he")
        stallTheDictionaries()
        letTheUpdateStart()
        val rest = CountDownLatch(1)
        worker.getSuggestedWords { rest.await(5, TimeUnit.SECONDS) }
        dictionaries.countDown()

        type(" ")

        val askedAgain = worker.mNonUIThreadHandler.hasMessages(1 /* MSG_GET_SUGGESTED_WORDS */)
        rest.countDown()
        assertFalse(askedAgain, "the same word went to the dictionaries twice")
        assertEquals("he ", ShadowInputMethodService.text)
    }

    @Test fun `typing at the end of the text does not ask the app what is around the cursor`() {
        type("hello wor")
        ShadowInputMethodService.textRequests = 0

        letTheUpdateStart()
        type("l")
        letTheUpdateStart()

        assertEquals(0, ShadowInputMethodService.textRequests)
    }

    /** What the text around the cursor is for: upstream's suggestions for words like "1ab". */
    @Test fun `a word that begins with digits is still seen whole`() {
        field("see 1")
        type("ab")
        assertEquals("1ab", wordAtCursor())
    }

    @Test fun `a word that goes on after the cursor is still seen whole`() {
        field("see 1", cursor = 4)
        type("ab")
        assertEquals("ab1", wordAtCursor())
    }

    @Test fun `what was after the cursor is not remembered once the cursor has moved`() {
        type("hello")
        val end = selectionEnd
        selectionStart = 2
        selectionEnd = 2
        latinIME.onUpdateSelection(end, end, 2, 2, -1, -1)
        assertEquals("hello", wordAtCursor())
    }

    private fun wordAtCursor() = inputLogic.mConnection.textAtCursorForSuggestions
        ?.getWordAtCursor(CompatBreakIterator.getWordInstance(Locale.ENGLISH))?.word?.toString()

    private fun field(text: String, cursor: Int = text.length) {
        ShadowInputMethodService.text = text
        selectionStart = cursor
        selectionEnd = cursor
        val info = EditorInfo().apply {
            inputType = ShadowInputMethodService.currentInputType
            initialSelStart = cursor
            initialSelEnd = cursor
        }
        latinIME.mHandler.onStartInput(info, false)
        latinIME.mHandler.onStartInputView(info, false)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2))
        waitForWorker()
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun type(text: String) = text.forEach {
        latinIME.onEvent(Event.createEventForCodePointFromUnknownSource(it.code))
    }

    private fun stallTheDictionaries() =
        worker.getSuggestedWords { dictionaries.await(5, TimeUnit.SECONDS) }

    private fun letTheUpdateStart() =
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(Constants.GET_SUGGESTED_WORDS_TIMEOUT.toLong()))

    private fun finishTheDictionaries() {
        dictionaries.countDown()
        waitForWorker()
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun waitForWorker() {
        val done = CountDownLatch(1)
        worker.getSuggestedWords { done.countDown() }
        assertTrue(done.await(5, TimeUnit.SECONDS), "the worker did not finish")
    }
}
