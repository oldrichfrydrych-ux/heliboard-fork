// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.haptics

import android.app.NotificationManager
import android.content.Intent
import android.media.AudioManager
import android.os.Looper
import android.os.VibrationAttributes
import android.os.Vibrator
import android.text.InputType
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.ImageButton
import androidx.activity.ComponentActivity
import androidx.core.content.edit
import helium314.keyboard.ShadowInputMethodService
import helium314.keyboard.event.HapticEvent
import helium314.keyboard.keyboard.KeyboardActionListener
import helium314.keyboard.keyboard.KeyboardActionListenerImpl
import helium314.keyboard.keyboard.KeyboardSwitcher
import helium314.keyboard.keyboard.TouchpadHandler
import helium314.keyboard.keyboard.internal.keyboard_parser.floris.KeyCode
import helium314.keyboard.latin.AudioAndHapticFeedbackManager
import helium314.keyboard.latin.InputAttributes
import helium314.keyboard.latin.LatinIME
import helium314.keyboard.latin.common.LocaleUtils.constructLocale
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.SubtypeSettings
import helium314.keyboard.latin.utils.ToolbarKey
import helium314.keyboard.latin.utils.onClickToolbarKey
import helium314.keyboard.latin.utils.onLongClickToolbarKey
import helium314.keyboard.latin.utils.prefs
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.anyFloat
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.Mockito.inOrder
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadow.api.Shadow
import org.robolectric.util.ReflectionHelpers
import java.time.Duration
import java.util.Locale
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** What can be felt of the keyboard outside the letters, and how it heeds the phone's settings. */
@RunWith(RobolectricTestRunner::class)
@Config(shadows = [ShadowInputMethodService::class, ShadowHaptics::class])
class KeyFeedbackTest {
    private val latinIME = Robolectric.setupService(LatinIME::class.java)
    private val prefs = latinIME.prefs()
    private val manager = AudioAndHapticFeedbackManager.getInstance()
    private val audio = mock(AudioManager::class.java)
    private val realAudio = ReflectionHelpers.getField<AudioManager?>(manager, "mAudioManager")
    private val vibrator get() = shadowOf(ReflectionHelpers.getField<Vibrator>(manager, "mVibrator"))
    private val mainView get() = KeyboardSwitcher.getInstance().mainKeyboardView!!

    @BeforeTest fun setUp() {
        `when`(audio.ringerMode).thenReturn(AudioManager.RINGER_MODE_NORMAL)
        ReflectionHelpers.setField(manager, "mAudioManager", audio)
        start()
    }

    @AfterTest fun tearDown() {
        ReflectionHelpers.setField(manager, "mAudioManager", realAudio)
        manager.onRingerModeChanged(false)
        prefs.edit { clear() }
    }

    private fun start(duration: Int = -1, distinct: Boolean = false, spaceSwipe: String? = null) {
        prefs.edit(commit = true) {
            clear()
            putBoolean(Settings.PREF_VIBRATE_ON, true)
            putBoolean(Settings.PREF_SOUND_ON, true)
            putInt(Settings.PREF_VIBRATION_DURATION_SETTINGS, duration)
            putBoolean(DistinctHaptics.PREF_DISTINCT_HAPTICS, distinct)
            if (spaceSwipe != null) putString(Settings.PREF_SPACE_HORIZONTAL_SWIPE, spaceSwipe)
        }
        val info = EditorInfo().apply { inputType = InputType.TYPE_CLASS_TEXT; packageName = "chat" }
        Settings.getInstance().loadSettings(latinIME, Locale.ENGLISH, InputAttributes(info, false, latinIME.packageName))
        KeyboardSwitcher.getInstance().onCreateInputView(latinIME, true)
        manager.onSettingsChanged(Settings.getValues())
    }

    private val View.haptics: ShadowHaptics get() = Shadow.extract(this)
    private fun idle(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    /** A key of the strip as it is there: in a window, and with Android's own feedback off. */
    private fun toolbarKey(key: ToolbarKey): ImageButton {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        return ImageButton(activity).also {
            it.tag = key
            it.isHapticFeedbackEnabled = false
            activity.setContentView(it)
            idle(50)
        }
    }

    @Test fun `a toolbar key is felt although its view has feedback switched off`() {
        val key = toolbarKey(ToolbarKey.UNDO)
        onClickToolbarKey(key) {}
        assertEquals(listOf(HapticFeedbackConstants.KEYBOARD_TAP), key.haptics.all)
    }

    @Test fun `nothing asks Android to overrule the phone's own setting`() {
        start(distinct = true)
        @Suppress("DEPRECATION") val overrule = HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING
        for (event in HapticEvent.entries - HapticEvent.NO_HAPTICS) {
            manager.performHapticFeedback(mainView, event)
            assertEquals(0, mainView.haptics.flags and overrule, "$event")
        }
        latinIME.hapticAndAudioFeedback(KeyCode.DELETE, 0, HapticEvent.KEY_PRESS)
        assertEquals(0, mainView.haptics.flags and overrule, "distinct")
    }

    @Test fun `a held arrow is felt as a hold and then ticks, without a sound`() {
        val key = toolbarKey(ToolbarKey.LEFT)
        var moved = 0
        key.isPressed = true
        onLongClickToolbarKey(key) { _, _ -> moved++ }
        assertEquals(listOf(HapticFeedbackConstants.LONG_PRESS), key.haptics.all, "felt twice at once")
        assertEquals(1, moved)
        idle(1000)
        key.isPressed = false
        idle(200)
        assertEquals(21, moved, "the cursor has to move as fast as before")
        val ticks = key.haptics.all.drop(1)
        assertEquals(setOf(HapticFeedbackConstants.CLOCK_TICK), ticks.toSet())
        assertTrue(ticks.size in 9..10, "${ticks.size} a second")
        verify(audio, never()).playSoundEffect(anyInt(), anyFloat())
    }

    @Test fun `a repeated key is a tick and not another press`() {
        latinIME.hapticAndAudioFeedback('a'.code, 1, HapticEvent.KEY_REPEAT)
        assertEquals(HapticFeedbackConstants.CLOCK_TICK, mainView.haptics.felt)
    }

    @Test fun `a duration of one's own is touch feedback to Android`() {
        start(duration = 30)
        manager.performHapticFeedback(mainView, HapticEvent.KEY_PRESS)
        assertEquals(30, vibrator.milliseconds)
        assertEquals(VibrationAttributes.USAGE_TOUCH, (vibrator.vibrationAttributesFromLastVibration as VibrationAttributes).usage)
        assertTrue(mainView.haptics.all.isEmpty())
    }

    @Test fun `a hold differs from a press with a duration of one's own too`() {
        start(duration = 30)
        manager.performHapticFeedback(mainView, HapticEvent.KEY_LONG_PRESS)
        assertEquals(listOf(HapticFeedbackConstants.LONG_PRESS), mainView.haptics.all)
    }

    @Test fun `no duration at all keeps the hold silent as well`() {
        start(duration = 0)
        manager.performHapticFeedback(mainView, HapticEvent.KEY_LONG_PRESS)
        assertTrue(mainView.haptics.all.isEmpty())
    }

    @Test fun `do not disturb is noticed when it is switched by itself`() {
        assertTrue(manager.mayVibrate())
        for (on in listOf(true, false)) {
            android.provider.Settings.Global.putInt(latinIME.contentResolver, "zen_mode", if (on) 1 else 0)
            latinIME.sendBroadcast(Intent(NotificationManager.ACTION_INTERRUPTION_FILTER_CHANGED))
            idle(50)
            if (on) assertFalse(manager.mayVibrate()) else assertTrue(manager.mayVibrate())
        }
    }

    @Test fun `the touchpad is felt when it shows`() {
        val listener = mock(KeyboardActionListener::class.java)
        val touchpad = TouchpadHandler()
        TouchpadHandler.setTouchpadModeActive(true)
        touchpad.enableTouchpadMove(10, 10, listener)
        inOrder(listener).run {
            verify(listener).onCustomRequest(KeyboardActionListener.CustomAction.TOUCHPAD_ON)
            verify(listener).onCustomRequest(KeyboardActionListener.CustomAction.PERFORM_HAPTIC)
        }
        idle(2000)
        verify(listener).onCustomRequest(KeyboardActionListener.CustomAction.PERFORM_HAPTIC) // once
        touchpad.disableTouchpadMode()
    }

    @Test fun `each language a swipe over the spacebar reaches is a tick`() {
        start(spaceSwipe = KeyboardActionListener.SwipeAction.SWITCH_LANGUAGE.name)
        val listener = KeyboardActionListenerImpl(latinIME, ReflectionHelpers.getField(latinIME, "mInputLogic"))
        val far = Settings.getValues().mLanguageSwipeDistance
        mainView.haptics.all.clear()
        listener.onHorizontalSpaceSwipe(far)
        assertTrue(mainView.haptics.all.isEmpty(), "there is only one language")
        for (tag in listOf("en-US", "es"))
            SubtypeSettings.addEnabledSubtype(prefs, SubtypeSettings.getResourceSubtypesForLocale(tag.constructLocale()).first())
        listener.onHorizontalSpaceSwipe(far)
        assertEquals(listOf(HapticFeedbackConstants.CLOCK_TICK), mainView.haptics.all)
    }
}
