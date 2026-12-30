// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.textedit

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.text.InputType
import androidx.test.core.app.ApplicationProvider
import helium314.keyboard.ShadowInputMethodManager2
import helium314.keyboard.ShadowInputMethodService
import helium314.keyboard.ShadowLocaleManagerCompat
import helium314.keyboard.event.Event
import helium314.keyboard.keyboard.internal.keyboard_parser.floris.KeyCode
import helium314.keyboard.latin.LatinIME
import helium314.keyboard.latin.ShadowKeyboardSwitcher
import helium314.keyboard.latin.common.Constants
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

/** What Enter offers on a long press, and what those keys send. */
@RunWith(RobolectricTestRunner::class)
@Config(shadows = [
    ShadowLocaleManagerCompat::class,
    ShadowInputMethodManager2::class,
    ShadowInputMethodService::class,
    ShadowKeyboardSwitcher::class,
])
class EnterSendKeysTest {
    private val latinIME = Robolectric.setupService(LatinIME::class.java)

    private val clipboard = "!icon/clipboard_action_key|!code/key_clipboard"
    private val emoji = "!icon/emoji_action_key|!code/key_emoji"
    private val previous = "!icon/previous_key|!code/key_action_previous"
    private val next = "!icon/next_key|!code/key_action_next"
    private val dividers = "!needsDividers!"
    private val task = "!icon/send_task|!code/${KeyCode.SEND_TASK}"
    private val event = "!icon/send_event|!code/${KeyCode.SEND_EVENT}"

    @BeforeTest fun setUp() {
        ShadowInputMethodService.reset()
        TextEditing.onFieldGone()
    }

    @AfterTest fun tearDown() {
        ShadowInputMethodService.reset()
        TextEditing.onFieldGone()
    }

    private fun install(name: String) = shadowOf(latinIME.packageManager).run {
        val activity = ComponentName(name, "$name.Main")
        addActivityIfNotPresent(activity)
        addIntentFilterForActivity(activity, IntentFilter(Intent.ACTION_SEND).apply {
            addCategory(Intent.CATEGORY_DEFAULT)
            addDataType("text/plain")
        })
        addIntentFilterForActivity(activity, IntentFilter(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
        })
    }

    private fun field(content: String, select: String = "") {
        ShadowInputMethodService.text = content
        val start = if (select.isEmpty()) content.length else content.indexOf(select)
        ShadowInputMethodService.selectionStart = start
        ShadowInputMethodService.selectionEnd = start + select.length
        latinIME.inputLogic.mConnection.resetCachesUponCursorMoveAndReturnSuccess(start, start + select.length, false)
    }

    private fun press(code: Int): Intent? {
        latinIME.onEvent(Event.createSoftwareKeypressEvent(
            Event.NOT_A_CODE_POINT, code, 0, Constants.NOT_A_COORDINATE, Constants.NOT_A_COORDINATE, false))
        return shadowOf(ApplicationProvider.getApplicationContext<Application>()).nextStartedActivity
    }

    private val Intent.sent get() = getStringExtra(Intent.EXTRA_TEXT)

    // what is offered

    @Test fun `the two take the place of the clipboard and the emoji`() {
        assertEquals("$task,$event", withSendKeys("$clipboard,$emoji", false, task = true, event = true))
    }

    @Test fun `the keys to other fields stay, with Task above the finger`() {
        // the last key where the order is fixed
        assertEquals("!fixedColumnOrder!4,$dividers,$previous,$next,$event,$task",
            withSendKeys("!fixedColumnOrder!4,!needsDividers!,$previous,$clipboard,$emoji,$next", false, task = true, event = true))
        assertEquals("!fixedColumnOrder!3,$dividers,$previous,$next,$event",
            withSendKeys("!fixedColumnOrder!4,!needsDividers!,$previous,$clipboard,$emoji,$next", false, task = false, event = true))
        // the first one where it is not
        assertEquals("$task,$event,$previous", withSendKeys("$previous,$clipboard", false, task = true, event = true))
    }

    @Test fun `with neither app Enter stays as it was`() {
        assertEquals("$clipboard,$emoji", withSendKeys("$clipboard,$emoji", false, task = false, event = false))
    }

    @Test fun `a password field offers no sending and no clipboard`() {
        assertEquals("!fixedColumnOrder!2,$dividers,$previous,$next",
            withSendKeys("!fixedColumnOrder!3,!needsDividers!,$previous,$clipboard,$next", true, task = true, event = true))
    }

    // what is sent

    @Test fun `the whole field is sent, wherever the cursor is, and stays there`() {
        install("cz.olda.tasks")
        field("Nákup\nzítra v 9 zubař")
        val intent = press(KeyCode.SEND_TASK)!!
        assertEquals("cz.olda.tasks", intent.`package`)
        assertEquals("Nákup\nzítra v 9 zubař", intent.sent)
        assertEquals("Nákup\nzítra v 9 zubař", ShadowInputMethodService.text)
    }

    @Test fun `a selection goes alone`() {
        install("cz.olda.doday")
        field("Nákup\nzítra v 9 zubař", "zítra v 9 zubař")
        val intent = press(KeyCode.SEND_EVENT)!!
        assertEquals("cz.olda.doday", intent.`package`)
        assertEquals("zítra v 9 zubař", intent.sent)
    }

    @Test fun `without a text an empty form opens`() {
        install("cz.olda.tasks")
        install("cz.olda.doday")
        field(" \n")
        val task = press(KeyCode.SEND_TASK)!!
        assertEquals(Intent.ACTION_SEND, task.action)
        assertEquals("", task.sent)
        val event = press(KeyCode.SEND_EVENT)!!
        assertEquals("cz.olda.doday", event.`package`)
        assertEquals(Intent.ACTION_MAIN, event.action)
        assertEquals(true, event.getBooleanExtra("cz.olda.doday.extra.OPEN_EDITOR", false))
        assertFalse(event.hasExtra(Intent.EXTRA_TEXT))
    }

    @Test fun `a password is never sent`() {
        install("cz.olda.tasks")
        ShadowInputMethodService.currentInputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        field("hunter2")
        assertEquals("", press(KeyCode.SEND_TASK)!!.sent)
    }

    @Test fun `too long a text opens nothing`() {
        install("cz.olda.tasks")
        field("a".repeat(TextEditing.MOST_CHARS + 1))
        assertNull(press(KeyCode.SEND_TASK))
    }

    @Test fun `an app that has gone since opens nothing`() {
        field("koupit mléko")
        assertNull(press(KeyCode.SEND_TASK))
    }

    @Test fun `sending leaves the edits to be undone`() {
        install("cz.olda.tasks")
        field("Můj kůň", "kůň")
        latinIME.inputLogic.editSelectedText(::withoutAccents)
        press(KeyCode.SEND_TASK)
        press(KeyCode.UNDO)
        assertEquals("Můj kůň", ShadowInputMethodService.text)
    }
}
