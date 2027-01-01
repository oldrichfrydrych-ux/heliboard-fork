// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.haptics

import android.media.AudioManager
import android.text.InputType
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.inputmethod.EditorInfo
import androidx.core.content.edit
import helium314.keyboard.ShadowInputMethodService
import helium314.keyboard.event.HapticEvent
import helium314.keyboard.keyboard.KeyboardSwitcher
import helium314.keyboard.keyboard.internal.keyboard_parser.floris.KeyCode
import helium314.keyboard.latin.AudioAndHapticFeedbackManager
import helium314.keyboard.latin.InputAttributes
import helium314.keyboard.latin.LatinIME
import helium314.keyboard.latin.common.Constants
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.prefs
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.anyFloat
import org.mockito.ArgumentMatchers.eq
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowView
import org.robolectric.util.ReflectionHelpers
import java.util.Locale
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Robolectric records only the call without flags, and the keyboard uses the one with them. */
@Implements(View::class)
class ShadowHaptics : ShadowView() {
    var felt = -1

    @Implementation
    fun performHapticFeedback(feedbackConstant: Int, flags: Int): Boolean {
        felt = feedbackConstant
        return true
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(shadows = [ShadowInputMethodService::class, ShadowHaptics::class])
class DistinctHapticsTest {
    private val latinIME = Robolectric.setupService(LatinIME::class.java)
    private val prefs = latinIME.prefs()
    private val view get() = KeyboardSwitcher.getInstance().mainKeyboardView!!
    private val haptics: ShadowHaptics get() = Shadow.extract(view)
    private val manager = AudioAndHapticFeedbackManager.getInstance()

    @AfterTest fun tearDown() = prefs.edit { clear() }

    private fun start(distinct: Boolean, vibrate: Boolean = true) {
        prefs.edit {
            clear()
            putBoolean(Settings.PREF_VIBRATE_ON, vibrate)
            putBoolean(Settings.PREF_SOUND_ON, true)
            putBoolean(DistinctHaptics.PREF_DISTINCT_HAPTICS, distinct)
        }
        val info = EditorInfo().apply { inputType = InputType.TYPE_CLASS_TEXT; packageName = "chat" }
        Settings.getInstance().loadSettings(latinIME, Locale.ENGLISH, InputAttributes(info, false, latinIME.packageName))
        KeyboardSwitcher.getInstance().onCreateInputView(latinIME, true)
        manager.onSettingsChanged(Settings.getValues())
    }

    /** The system constant a press of [code] asks for, or -1 when it asks for none. */
    private fun feltFor(code: Int, event: HapticEvent = HapticEvent.KEY_PRESS): Int {
        haptics.felt = -1
        latinIME.hapticAndAudioFeedback(code, 0, event)
        return haptics.felt
    }

    private val everyKey = listOf(
        'a'.code, Constants.CODE_SPACE, Constants.CODE_ENTER, KeyCode.SHIFT_ENTER, KeyCode.INLINE_EMOJI_SEARCH_DONE,
        KeyCode.DELETE, KeyCode.SHIFT, KeyCode.SYMBOL_ALPHA, KeyCode.SYMBOL, KeyCode.ALPHA,
    )

    @Test fun `with the setting off every key feels as it always did`() {
        start(distinct = false)
        assertEquals(setOf(HapticFeedbackConstants.KEYBOARD_TAP), everyKey.map { feltFor(it) }.toSet())
    }

    @Test fun `Enter, delete and Shift can be told from a letter`() {
        start(distinct = true)
        for (code in listOf('a'.code, Constants.CODE_SPACE))
            assertEquals(HapticFeedbackConstants.KEYBOARD_TAP, feltFor(code), "$code")
        for (code in listOf(Constants.CODE_ENTER, KeyCode.SHIFT_ENTER, KeyCode.INLINE_EMOJI_SEARCH_DONE))
            assertEquals(HapticFeedbackConstants.CONFIRM, feltFor(code), "$code")
        assertEquals(HapticFeedbackConstants.CLOCK_TICK, feltFor(KeyCode.DELETE))
        assertEquals(HapticFeedbackConstants.CLOCK_TICK, feltFor(KeyCode.DELETE, HapticEvent.KEY_REPEAT))
        for (code in listOf(KeyCode.SHIFT, KeyCode.SYMBOL_ALPHA, KeyCode.SYMBOL, KeyCode.ALPHA))
            assertEquals(HapticFeedbackConstants.VIRTUAL_KEY, feltFor(code), "$code")
    }

    @Test fun `it vibrates only when the keyboard may vibrate at all`() {
        start(distinct = true, vibrate = false)
        assertEquals(setOf(-1), everyKey.map { feltFor(it) }.toSet())
    }

    @Test fun `a press that should not be felt is not`() {
        start(distinct = true)
        assertEquals(-1, feltFor(Constants.CODE_ENTER, HapticEvent.NO_HAPTICS))
    }

    /** Sound hangs on the event, which is why the role stands beside it. */
    @Test fun `the keys keep their sounds`() {
        val audio = mock(AudioManager::class.java)
        `when`(audio.ringerMode).thenReturn(AudioManager.RINGER_MODE_NORMAL)
        val real = ReflectionHelpers.getField<AudioManager?>(manager, "mAudioManager")
        ReflectionHelpers.setField(manager, "mAudioManager", audio)
        start(distinct = true)
        for ((code, sound) in listOf(
            Constants.CODE_ENTER to AudioManager.FX_KEYPRESS_RETURN,
            Constants.CODE_SPACE to AudioManager.FX_KEYPRESS_SPACEBAR,
            KeyCode.DELETE to AudioManager.FX_KEYPRESS_DELETE,
            'a'.code to AudioManager.FX_KEYPRESS_STANDARD,
        )) {
            latinIME.hapticAndAudioFeedback(code, 0, HapticEvent.KEY_PRESS)
            verify(audio).playSoundEffect(eq(sound), anyFloat())
        }
        ReflectionHelpers.setField(manager, "mAudioManager", real)
    }

    @Test fun `a swipe is felt at its start and when it has written a word`() {
        start(distinct = true)
        DistinctHaptics.performForSwipeStart(view)
        assertEquals(HapticFeedbackConstants.GESTURE_START, haptics.felt)
        for (nothing in listOf(null, "")) {
            DistinctHaptics.performForSwipeEnd(view, nothing)
            assertEquals(HapticFeedbackConstants.GESTURE_START, haptics.felt)
        }
        DistinctHaptics.performForSwipeEnd(view, "ahoj")
        assertEquals(HapticFeedbackConstants.GESTURE_END, haptics.felt)
    }

    @Test fun `before Android 11 Enter taps and a swipe is silent`() {
        for (role in listOf(HapticRole.ENTER, HapticRole.SWIPE_START, HapticRole.SWIPE_END))
            assertNull(DistinctHaptics.constantOf(role, api = 29), "$role")
        assertEquals(HapticFeedbackConstants.CLOCK_TICK, DistinctHaptics.constantOf(HapticRole.DELETE, api = 24))
        assertEquals(HapticFeedbackConstants.VIRTUAL_KEY, DistinctHaptics.constantOf(HapticRole.SWITCH, api = 24))
    }
}
