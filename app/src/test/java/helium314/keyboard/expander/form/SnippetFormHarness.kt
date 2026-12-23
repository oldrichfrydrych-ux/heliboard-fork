// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.expander.form

import android.os.Handler
import android.os.Message
import android.view.View
import android.view.inputmethod.EditorInfo
import androidx.core.content.edit
import helium314.keyboard.ShadowInputMethodService
import helium314.keyboard.ShadowInputMethodService.Companion.composingEnd
import helium314.keyboard.ShadowInputMethodService.Companion.composingStart
import helium314.keyboard.ShadowInputMethodService.Companion.selectionEnd
import helium314.keyboard.ShadowInputMethodService.Companion.selectionStart
import helium314.keyboard.event.Event
import helium314.keyboard.expander.Snippet
import helium314.keyboard.expander.SnippetStore
import helium314.keyboard.expander.SnippetUsage
import helium314.keyboard.expander.TextExpanderController
import helium314.keyboard.expander.TriggerMode
import helium314.keyboard.latin.LatinIME
import helium314.keyboard.latin.suggestions.SuggestionStripView
import helium314.keyboard.latin.common.Constants
import helium314.keyboard.latin.utils.prefs
import org.robolectric.Robolectric
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowLog
import kotlin.test.BeforeTest

/**
 * Driving real input into a real `LatinIME`, for the tests that cannot be written any other way.
 *
 * A copy of `ExpanderInputLogicTest`'s harness rather than a reuse of it, for the reason that file
 * gives for not reusing `InputLogicTest`'s: the message queue a shadow `Handler` writes to is
 * private to the file that declares it. Shared here by inheritance so that the two form test
 * classes pay for it once between them.
 *
 * It is deliberately thinner than the one it is modelled on: no dictionary shadow, because what the
 * form asserts is that text does *not* reach the field, and nothing is learned from text that was
 * never inserted.
 */
abstract class SnippetFormHarness {

    protected val latinIME: LatinIME = Robolectric.setupService(LatinIME::class.java)

    protected val text get() = ShadowInputMethodService.text
    protected val cursor get() = ShadowInputMethodService.cursor

    init {
        ShadowLog.setupLogging()
        ShadowLog.stream = System.out
    }

    /**
     * Whether `LatinIME` is given a suggestion strip before each test.
     *
     * This harness never creates an input view, so the field is null and the real
     * `hasSuggestionStripView()` answers false -- and the feature refuses to open a form where
     * nothing could ever draw it, on purpose. A test that drives a form through a real expansion
     * therefore needs one; `SnippetFormWithoutStripTest` turns this off to prove the refusal.
     *
     * Set by reflection rather than by shadowing `LatinIME`: `ShadowInputMethodService` already
     * shadows its superclass, and Robolectric gives one instance one shadow.
     */
    protected open val hasSuggestionStrip: Boolean = true

    private val stripField = LatinIME::class.java
        .getDeclaredField("mSuggestionStripView").apply { isAccessible = true }

    /** The strip set above, for a test that asserts what the keyboard ended up drawing on it. */
    protected val suggestionStrip: View get() = stripField.get(latinIME) as View

    @BeforeTest fun resetEverything() {
        ShadowInputMethodService.reset()
        SnippetFormController.onChanged = null
        stripField.set(
            latinIME,
            if (hasSuggestionStrip) SuggestionStripView(latinIME, null) else null,
        )
        latinIME.prefs().edit { clear() }
        TextExpanderController.forget()
        // Counted in a process-wide object, so without this a test reads the expansions of every
        // test that ran before it in the same class.
        SnippetUsage.resetForTest()
        SnippetFormController.cancel()
        setText("")
    }

    protected fun snippet(trigger: String, expansion: String, mode: TriggerMode) {
        SnippetStore.setEnabled(latinIME, true)
        SnippetStore.upsert(latinIME, null, Snippet(trigger, expansion, mode))
    }

    protected fun setText(newText: String) {
        ShadowInputMethodService.text = newText
        selectionStart = newText.length
        selectionEnd = selectionStart
        composingStart = -1
        composingEnd = -1
        val ei = EditorInfo()
        ei.inputType = ShadowInputMethodService.currentInputType
        latinIME.mHandler.onStartInput(ei, false)
        latinIME.mHandler.onStartInputView(ei, false)
        handleMessages()
    }

    /** A tap on a row in the snippets panel, which is all the panel itself does. */
    protected fun insertSnippet(snippet: Snippet) {
        latinIME.insertSnippet(snippet)
        handleMessages()
    }

    protected fun setCursorPosition(start: Int, end: Int = start) {
        val oldStart = selectionStart
        val oldEnd = selectionEnd
        selectionStart = start
        selectionEnd = end
        latinIME.onUpdateSelection(oldStart, oldEnd, start, end, composingStart, composingEnd)
        handleMessages()
    }

    protected fun chainInput(text: String) = text.forEach { input(it) }

    protected fun input(char: Char) {
        latinIME.onEvent(Event.createEventForCodePointFromUnknownSource(char.code))
        handleMessages()
    }

    protected fun functionalKeyPress(keyCode: Int) {
        latinIME.onEvent(Event.createSoftwareKeypressEvent(
            Event.NOT_A_CODE_POINT, keyCode, 0,
            Constants.NOT_A_COORDINATE, Constants.NOT_A_COORDINATE, false))
        handleMessages()
    }

    protected fun handleMessages() {
        while (formMessages.isNotEmpty()) {
            latinIME.mHandler.handleMessage(formMessages.first())
            formMessages.removeAt(0)
        }
        while (formDelayedMessages.isNotEmpty()) {
            val msg = formDelayedMessages.first()
            if (msg.what != 2) // MSG_UPDATE_SUGGESTION_STRIP, 500 ms away and irrelevant here
                latinIME.mHandler.handleMessage(msg)
            formDelayedMessages.removeAt(0)
            while (formMessages.isNotEmpty()) {
                latinIME.mHandler.handleMessage(formMessages.first())
                formMessages.removeAt(0)
            }
        }
    }
}

internal val formMessages = mutableListOf<Message>()
internal val formDelayedMessages = mutableListOf<Message>()

@Implements(Handler::class)
class FormShadowHandler {
    @Implementation
    fun sendMessage(message: Message) {
        formMessages.add(message)
    }
    @Implementation
    fun sendMessageDelayed(message: Message, delay: Long) {
        formDelayedMessages.add(message)
    }
}
