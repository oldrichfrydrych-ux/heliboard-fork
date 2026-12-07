// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.expander

import android.os.Handler
import android.os.Message
import android.text.InputType
import android.view.inputmethod.EditorInfo
import androidx.core.content.edit
import helium314.keyboard.ShadowInputMethodManager2
import helium314.keyboard.ShadowInputMethodService
import helium314.keyboard.ShadowInputMethodService.Companion.composingEnd
import helium314.keyboard.ShadowInputMethodService.Companion.composingStart
import helium314.keyboard.ShadowInputMethodService.Companion.selectedText
import helium314.keyboard.ShadowInputMethodService.Companion.selectionEnd
import helium314.keyboard.ShadowInputMethodService.Companion.selectionStart
import helium314.keyboard.ShadowLocaleManagerCompat
import helium314.keyboard.event.Event
import helium314.keyboard.expander.ExpanderShadowFacilitator.Companion.lastAddedWord
import helium314.keyboard.keyboard.KeyboardSwitcher
import helium314.keyboard.keyboard.MainKeyboardView
import helium314.keyboard.keyboard.internal.keyboard_parser.floris.KeyCode
import helium314.keyboard.latin.DictionaryFacilitatorImpl
import helium314.keyboard.latin.LatinIME
import helium314.keyboard.latin.NgramContext
import helium314.keyboard.latin.RichInputConnection
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.inputlogic.InputLogic
import helium314.keyboard.latin.common.Constants
import helium314.keyboard.latin.utils.prefs
import org.junit.runner.RunWith
import org.mockito.Mockito
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowLog
import kotlin.math.min
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The expander driven through real input, which is the only way its two hooks into
 * `InputLogic` can be checked at all.
 *
 * What the pure engine tests cannot see is everything that happens *around* the decision: that
 * `RichInputConnection`'s cached text and expected cursor position still describe the field
 * afterwards, and that no expansion or revert teaches the personal dictionary anything. Both are
 * asserted here — the first by [checkConnectionConsistency] after every keystroke, the second by
 * the dictionary shadow recording what it was asked to learn.
 *
 * The harness is modelled on `InputLogicTest`, whose own shadows cannot be reused: its message
 * queue is private to that file. One thing it cannot do is shift — the shadowed
 * `KeyboardSwitcher` never builds a keyboard, so `keyboardCapsMode` is permanently `OFF` and a
 * manually pressed capital cannot be simulated. The case rules are covered in `ExpanderEngineTest`
 * against an explicit flag, and how that flag is sourced is checked on the device.
 */
@RunWith(RobolectricTestRunner::class)
@Config(shadows = [
    ShadowLocaleManagerCompat::class,
    ShadowInputMethodManager2::class,
    ShadowInputMethodService::class,
    ExpanderShadowKeyboardSwitcher::class,
    ExpanderShadowHandler::class,
    ExpanderShadowFacilitator::class,
])
class ExpanderInputLogicTest {
    private val latinIME = Robolectric.setupService(LatinIME::class.java)
    // mInputLogic is package-private to helium314.keyboard.latin, and this test deliberately
    // lives beside the feature rather than inside upstream's package.
    private val inputLogicReader = LatinIME::class.java
        .getDeclaredField("mInputLogic").apply { isAccessible = true }
    private val inputLogic get() = inputLogicReader.get(latinIME) as InputLogic
    private val connection: RichInputConnection get() = inputLogic.mConnection
    private val beforeComposingReader = RichInputConnection::class.java
        .getDeclaredField("mCommittedTextBeforeComposingText").apply { isAccessible = true }
    private val connectionTextBeforeComposingText
        get() = (beforeComposingReader.get(connection) as CharSequence).toString()
    private val composingReader = RichInputConnection::class.java
        .getDeclaredField("mComposingText").apply { isAccessible = true }
    private val connectionComposingText get() = (composingReader.get(connection) as CharSequence).toString()

    private val text get() = ShadowInputMethodService.text
    private val cursor get() = ShadowInputMethodService.cursor
    private val textBeforeCursor get() = ShadowInputMethodService.textBeforeCursor
    private val textAfterCursor get() = ShadowInputMethodService.textAfterCursor
    private val composingText get() = ShadowInputMethodService.composingText

    init {
        ShadowLog.setupLogging()
        ShadowLog.stream = System.out
    }

    // ------- the expansion itself -------

    @Test fun anImmediateTriggerExpandsAsItIsTyped() {
        snippet(";dk", "Děkuji", TriggerMode.IMMEDIATE)
        chainInput(";dk")
        assertEquals("Děkuji", text)
        assertEquals(6, cursor)
    }

    /**
     * Review Focus: matching ignores case, so the per-keystroke gate must too. A trigger stored
     * with a capital at the end used to be unreachable in lower case — refused by the gate before
     * any matching happened, with nothing said about why.
     */
    @Test fun anImmediateTriggerEndingInACapitalFiresWhenTypedInLowerCase() {
        snippet(";dK", "Děkuji", TriggerMode.IMMEDIATE)
        chainInput(";dk")
        assertEquals("Děkuji", text)
    }

    /**
     * Reported from the device: this exact snippet "does nothing". Its expansion starts lower
     * case and contains a space, and its trigger ends in a letter no other test uses — so if any
     * of that mattered, this is where it would show.
     */
    @Test fun theSnippetReportedFromTheDeviceFires() {
        snippet(";adr", "my address", TriggerMode.IMMEDIATE)
        chainInput(";adr")
        assertEquals("my address", text)
    }

    @Test fun theSnippetReportedFromTheDeviceFiresMidSentence() {
        snippet(";adr", "my address", TriggerMode.IMMEDIATE)
        chainInput("hello ;adr")
        assertEquals("hello my address", text)
    }

    /** The same snippet left on the default mode needs its separator, and does nothing without
     *  one — which is what "does nothing" looks like from the outside. */
    @Test fun theSameSnippetOnTheDelimiterModeDoesNothingUntilASeparator() {
        snippet(";adr", "my address", TriggerMode.ON_DELIMITER)
        chainInput(";adr")
        assertEquals(";adr", text)
        input(' ')
        assertEquals("my address ", text)
    }

    @Test fun anImmediateExpansionDoesNotLearnTheTrigger() {
        snippet(";dk", "Děkuji", TriggerMode.IMMEDIATE)
        chainInput(";dk")
        input(' ')
        assertEquals("", lastAddedWord)
    }

    // ------- backspace reverts it -------

    @Test fun backspaceAfterAnImmediateExpansionRestoresTheTrigger() {
        snippet(";dk", "Děkuji", TriggerMode.IMMEDIATE)
        chainInput(";dk")
        functionalKeyPress(KeyCode.DELETE)
        assertEquals(";dk", text)
        assertEquals(3, cursor)
    }

    @Test fun backspaceAfterADelimiterExpansionRestoresTheTriggerAndItsSeparator() {
        snippet(";dk", "Děkuji", TriggerMode.ON_DELIMITER)
        chainInput(";dk ")
        assertEquals("Děkuji ", text)
        functionalKeyPress(KeyCode.DELETE)
        assertEquals(";dk ", text)
    }

    /**
     * The expander must leave the personal dictionary alone, reverting included. A revert that
     * left the connection's caches describing text that is no longer there made the next cursor
     * update arrive as a surprise, which restarted composing on the restored abbreviation and had
     * the next separator learn it.
     */
    @Test fun revertingAnExpansionDoesNotLearnTheTrigger() {
        snippet(";dk", "Děkuji", TriggerMode.IMMEDIATE)
        chainInput(";dk")
        functionalKeyPress(KeyCode.DELETE)
        input(' ')
        assertEquals("", lastAddedWord)
    }

    @Test fun typingOnAfterAnExpansionLeavesNothingToRevert() {
        snippet(";dk", "Děkuji", TriggerMode.IMMEDIATE)
        chainInput(";dk")
        input('x')
        functionalKeyPress(KeyCode.DELETE)
        assertEquals("Děkuji", text)
    }

    // ------- the record belongs to one place in one field -------

    /** The user tapped away and tapped back: the text in front of the cursor looks exactly as it
     *  did, but a backspace now means a backspace. */
    @Test fun aCursorMoveMeansBackspaceDeletesRatherThanReverts() {
        snippet(";dk", "Děkuji", TriggerMode.IMMEDIATE)
        chainInput(";dk")
        setCursorPosition(0)
        setCursorPosition(6)
        functionalKeyPress(KeyCode.DELETE)
        assertEquals("Děkuj", text)
    }

    /** A different field whose text already ends the same way — a draft, an earlier message, the
     *  same signature typed by hand — is not something the expander may rewrite. */
    @Test fun anotherTextFieldWithTheSameTextIsNotReverted() {
        snippet(";dk", "Děkuji", TriggerMode.IMMEDIATE)
        chainInput(";dk")
        setText("Děkuji")
        functionalKeyPress(KeyCode.DELETE)
        assertEquals("Děkuj", text)
    }

    // ------- inserting from the panel -------

    @Test fun insertingFromThePanelWithNothingTypedAppendsTheExpansion() {
        val s = Snippet(";dk", "Děkuji", TriggerMode.IMMEDIATE)
        snippet(s.trigger, s.expansion, s.mode)
        insertSnippet(s)
        assertEquals("Děkuji", text)
        assertEquals(6, cursor)
    }

    @Test fun insertingFromThePanelReplacesTheHalfTypedTrigger() {
        val s = Snippet(";dkx", "Děkuji", TriggerMode.ON_DELIMITER)
        snippet(s.trigger, s.expansion, s.mode)
        chainInput(";d")
        insertSnippet(s)
        assertEquals("Děkuji", text)
    }

    @Test fun insertingFromThePanelKeepsTheTextBeforeTheQuery() {
        val s = Snippet(";dkx", "Děkuji", TriggerMode.ON_DELIMITER)
        snippet(s.trigger, s.expansion, s.mode)
        chainInput("ahoj ;d")
        insertSnippet(s)
        assertEquals("ahoj Děkuji", text)
    }

    @Test fun insertingFromThePanelHonoursTheCursorPlaceholder() {
        val s = Snippet(";zj", "Dear {cursor}, bye", TriggerMode.ON_DELIMITER)
        snippet(s.trigger, s.expansion, s.mode)
        insertSnippet(s)
        assertEquals("Dear , bye", text)
        assertEquals(5, cursor)
    }

    @Test fun backspaceAfterAPanelInsertionRestoresWhatWasTyped() {
        val s = Snippet(";dkx", "Děkuji", TriggerMode.ON_DELIMITER)
        snippet(s.trigger, s.expansion, s.mode)
        chainInput(";d")
        insertSnippet(s)
        functionalKeyPress(KeyCode.DELETE)
        assertEquals(";d", text)
    }

    @Test fun aPanelInsertionDoesNotLearnAnything() {
        val s = Snippet(";dk", "Děkuji", TriggerMode.IMMEDIATE)
        snippet(s.trigger, s.expansion, s.mode)
        insertSnippet(s)
        input(' ')
        assertEquals("", lastAddedWord)
    }

    /**
     * Review Focus: an automatic expansion is refused in a password field, because pasting a
     * stored snippet into one by accident is the mistake that guard exists to prevent. Tapping a
     * snippet is not an accident, and refusing it would look like the panel was broken.
     */
    @Test fun insertingFromThePanelWorksInAPasswordField() {
        val s = Snippet(";dk", "Děkuji", TriggerMode.IMMEDIATE)
        snippet(s.trigger, s.expansion, s.mode)
        setInputType(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
        insertSnippet(s)
        assertEquals("Děkuji", text)
    }

    /**
     * Review, critical: the toolbar key reached `InputLogic`'s `default:` branch, which logs
     * "unknown event" and then throws in a debug build — which is the build that gets installed.
     * So the first press of the new key killed the keyboard and the panel never opened. The key
     * must do nothing here: `KeyboardState` is what opens the panel.
     */
    @Test fun theSnippetsKeyIsNotAnUnknownEvent() {
        functionalKeyPress(KeyCode.SNIPPETS)
        assertEquals("", text)
    }

    /**
     * Review, important: a pending auto-space was neither inserted nor cleared, so a snippet
     * arrived glued to the previous word and the space then turned up in front of whatever was
     * typed next. `onTextInput` — the other path that inserts text from outside a keystroke —
     * handles both.
     */
    @Test fun insertingFromThePanelHonoursAPendingAutoSpace() {
        latinIME.prefs().edit { putBoolean(Settings.PREF_AUTOSPACE_AFTER_PUNCTUATION, true) }
        val s = Snippet(";dk", "Děkuji", TriggerMode.IMMEDIATE)
        snippet(s.trigger, s.expansion, s.mode)
        chainInput("ahoj.")
        insertSnippet(s)
        assertEquals("ahoj. Děkuji", text)
        input('x')
        assertEquals("ahoj. Děkujix", text)
    }

    /**
     * The flow the design names for `{selection}`: select, open the panel, tap.
     *
     * It is the only path where a selection can exist — typing a trigger means nothing is
     * selected, and the suggestion chip needs a non-empty query, which a selection rules out. So
     * "select, then open the panel" is not a limitation to work around, it is how wrapping works.
     */
    @Test fun insertingFromThePanelWrapsTheSelection() {
        val s = Snippet(";q", "„{selection}“", TriggerMode.ON_DELIMITER)
        snippet(s.trigger, s.expansion, s.mode)
        setText("ahoj")
        setCursorPosition(0, 4)
        insertSnippet(s)
        assertEquals("„ahoj“", text)
    }

    /**
     * Review, critical: the panel filtered its list by one rule and the tap replaced by another.
     *
     * `panelQuery` returns "" when there is a selection — a tap replaces the selection and takes
     * nothing extra — but `panelInsertion` computed its own query from `getTextBeforeCursor`,
     * which with a selection returns the text before the *selection start*. So selecting part of a
     * word and tapping a snippet deleted the rest of that word, silently, in the one flow the
     * design names as the way to reach `{selection}`.
     */
    @Test fun insertingOverAMidWordSelectionKeepsWhatCameBeforeIt() {
        val s = Snippet(";q", "„{selection}“", TriggerMode.ON_DELIMITER)
        snippet(s.trigger, s.expansion, s.mode)
        setText("ahoj")
        setCursorPosition(1, 4)
        insertSnippet(s)
        assertEquals("a„hoj“", text)
    }

    /**
     * Review, critical: one backspace destroyed the wrapped text.
     *
     * The revert record stores what the insertion took away so backspace can put it back, and for
     * a panel insertion that was the query — empty when a selection was consumed. So reverting
     * deleted all six characters of `„ahoj“` and committed nothing in their place.
     */
    @Test fun backspaceAfterWrappingASelectionBringsTheSelectionBack() {
        val s = Snippet(";q", "„{selection}“", TriggerMode.ON_DELIMITER)
        snippet(s.trigger, s.expansion, s.mode)
        setText("ahoj")
        setCursorPosition(0, 4)
        insertSnippet(s)
        assertEquals("„ahoj“", text)
        functionalKeyPress(KeyCode.DELETE)
        assertEquals("ahoj", text)
    }

    @Test fun aTypedExpansionResolvesANestedSnippet() {
        snippet(";sig", "Jan Novák", TriggerMode.ON_DELIMITER)
        snippet(";bye", "Bye, {snippet:;sig}", TriggerMode.IMMEDIATE)
        chainInput(";bye")
        assertEquals("Bye, Jan Novák", text)
    }

    // ------- helper functions -------

    @BeforeTest fun reset() {
        ShadowInputMethodService.reset()
        lastAddedWord = ""
        latinIME.prefs().edit { clear() }
        TextExpanderController.forget()
        setText("")
    }

    private fun snippet(trigger: String, expansion: String, mode: TriggerMode) {
        SnippetStore.setEnabled(latinIME, true)
        SnippetStore.upsert(latinIME, null, Snippet(trigger, expansion, mode))
    }

    /** A tap on a panel row, which is all the panel itself does. */
    private fun insertSnippet(snippet: Snippet) {
        latinIME.insertSnippet(snippet)
        handleMessages()
        checkConnectionConsistency()
    }

    /** The input type only takes effect when input starts, as in `InputLogicTest`. */
    private fun setInputType(inputType: Int) {
        ShadowInputMethodService.currentInputType = inputType
        setText(text)
    }

    private fun chainInput(text: String) = text.forEach { input(it) }

    /**
     * One keystroke. Unlike `InputLogicTest`'s version this does not assert that the character
     * landed verbatim — the whole point of an expansion is that the keystroke which completes a
     * trigger rewrites what is in front of the cursor.
     */
    private fun input(char: Char) {
        latinIME.onEvent(Event.createEventForCodePointFromUnknownSource(char.code))
        handleMessages()
        checkConnectionConsistency()
    }

    private fun functionalKeyPress(keyCode: Int) {
        latinIME.onEvent(Event.createSoftwareKeypressEvent(
            Event.NOT_A_CODE_POINT, keyCode, 0, Constants.NOT_A_COORDINATE, Constants.NOT_A_COORDINATE, false))
        handleMessages()
        checkConnectionConsistency()
    }

    private fun setCursorPosition(start: Int, end: Int = start) {
        val oldStart = selectionStart
        val oldEnd = selectionEnd
        selectionStart = start
        selectionEnd = end
        latinIME.onUpdateSelection(oldStart, oldEnd, start, end, composingStart, composingEnd)
        handleMessages()
        checkConnectionConsistency()
    }

    private fun setText(newText: String) {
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
        checkConnectionConsistency()
    }

    /** The connection's cached text and expected cursor position must still describe the field.
     *  Copied from `InputLogicTest`, because an expansion is exactly the kind of edit that can
     *  leave them behind. */
    private fun checkConnectionConsistency() {
        val expectedConnectionComposingText = if (composingStart == -1 || composingEnd == -1) ""
        else text.substring(composingStart, min(composingEnd, selectionEnd))
        assert(composingText.startsWith(expectedConnectionComposingText))
        val textBeforeComposingText = if (composingStart == -1) textBeforeCursor else text.substring(0, composingStart)
        assertEquals(selectionStart, connection.expectedSelectionStart)
        assertEquals(selectionEnd, connection.expectedSelectionEnd)
        assertEquals(textBeforeComposingText, connectionTextBeforeComposingText)
        assertEquals(expectedConnectionComposingText, connectionComposingText)
        assertEquals(textBeforeCursor, connection.getTextBeforeCursor(textBeforeCursor.length, 0).toString())
        assertEquals(textAfterCursor, connection.getTextAfterCursor(textAfterCursor.length, 0).toString())
        assertEquals(textBeforeCursor + selectedText + textAfterCursor, text)
    }

    private fun handleMessages() {
        while (expanderMessages.isNotEmpty()) {
            latinIME.mHandler.handleMessage(expanderMessages.first())
            expanderMessages.removeAt(0)
        }
        while (expanderDelayedMessages.isNotEmpty()) {
            val msg = expanderDelayedMessages.first()
            if (msg.what != 2) // MSG_UPDATE_SUGGESTION_STRIP, irrelevant here and 500 ms away
                latinIME.mHandler.handleMessage(msg)
            expanderDelayedMessages.removeAt(0)
            while (expanderMessages.isNotEmpty()) {
                latinIME.mHandler.handleMessage(expanderMessages.first())
                expanderMessages.removeAt(0)
            }
        }
    }
}

private val expanderMessages = mutableListOf<Message>()
private val expanderDelayedMessages = mutableListOf<Message>()

@Implements(Handler::class)
class ExpanderShadowHandler {
    @Implementation
    fun sendMessage(message: Message) {
        expanderMessages.add(message)
    }
    @Implementation
    fun sendMessageDelayed(message: Message, delay: Long) {
        expanderDelayedMessages.add(message)
    }
}

@Implements(KeyboardSwitcher::class)
class ExpanderShadowKeyboardSwitcher {
    @Implementation
    fun getMainKeyboardView(): MainKeyboardView = Mockito.mock(MainKeyboardView::class.java)
    @Implementation
    fun setKeyboard(keyboardId: Int, toggleState: KeyboardSwitcher.KeyboardSwitchState) = Unit
    @Implementation
    fun setOneHandedModeEnabled(enabled: Boolean, force: Boolean) = Unit
}

/** Records what the keyboard asked the personal dictionary to learn, so a test can assert that
 *  the expander asked for nothing. */
@Implements(DictionaryFacilitatorImpl::class)
class ExpanderShadowFacilitator {
    @Implementation
    fun addToUserHistory(suggestion: String, wasAutoCapitalized: Boolean,
                         ngramContext: NgramContext, timeStampInSeconds: Long,
                         blockPotentiallyOffensive: Boolean) {
        lastAddedWord = suggestion
    }
    companion object {
        var lastAddedWord = ""
    }
}
