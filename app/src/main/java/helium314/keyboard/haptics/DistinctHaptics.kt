// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.haptics

import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.View
import helium314.keyboard.event.HapticEvent
import helium314.keyboard.keyboard.internal.keyboard_parser.floris.KeyCode
import helium314.keyboard.latin.AudioAndHapticFeedbackManager
import helium314.keyboard.latin.common.Constants
import helium314.keyboard.latin.utils.prefs

/** What a vibration is about. */
enum class HapticRole { LETTER, ENTER, DELETE, SWITCH, SWIPE_START, SWIPE_END }

/**
 * Vibrations that tell Enter, delete, Shift and a swipe from a letter.
 *
 * The role goes beside upstream's [HapticEvent] and not instead of it, because the sound of a key
 * hangs on that event. With the setting off nothing here does anything.
 *
 * Each role is one of the system's own constants, never a length: how strong they are is up to the
 * phone and to what its owner has set.
 */
object DistinctHaptics {
    const val PREF_DISTINCT_HAPTICS = "distinct_haptics"
    const val DEFAULT = false

    fun roleOf(code: Int): HapticRole = when (code) {
        Constants.CODE_ENTER, KeyCode.SHIFT_ENTER, KeyCode.INLINE_EMOJI_SEARCH_DONE -> HapticRole.ENTER
        KeyCode.DELETE -> HapticRole.DELETE
        KeyCode.SHIFT, KeyCode.CAPS_LOCK, KeyCode.SYMBOL, KeyCode.ALPHA, KeyCode.SYMBOL_ALPHA, KeyCode.NUMPAD -> HapticRole.SWITCH
        else -> HapticRole.LETTER
    }

    /** The system's constant for [role] on Android [api]. Null leaves it to what the keyboard always
     *  did, which is a tap for a key and nothing for a swipe. */
    fun constantOf(role: HapticRole, api: Int = Build.VERSION.SDK_INT): Int? = when (role) {
        HapticRole.LETTER -> null
        HapticRole.DELETE -> HapticFeedbackConstants.CLOCK_TICK
        HapticRole.SWITCH -> HapticFeedbackConstants.VIRTUAL_KEY
        // these three came with Android 11
        HapticRole.ENTER -> if (api >= Build.VERSION_CODES.R) HapticFeedbackConstants.CONFIRM else null
        HapticRole.SWIPE_START -> if (api >= Build.VERSION_CODES.R) HapticFeedbackConstants.GESTURE_START else null
        HapticRole.SWIPE_END -> if (api >= Build.VERSION_CODES.R) HapticFeedbackConstants.GESTURE_END else null
    }

    /** Vibrates for the key [code] in its own way. False when it has none, and the usual vibration
     *  should follow. */
    @JvmStatic
    fun performForKey(view: View?, code: Int, event: HapticEvent): Boolean =
        (event == HapticEvent.KEY_PRESS || event == HapticEvent.KEY_REPEAT) && perform(view, roleOf(code))

    @JvmStatic
    fun performForSwipeStart(view: View?) {
        perform(view, HapticRole.SWIPE_START)
    }

    /** [word] is what the swipe wrote, which may be nothing. */
    @JvmStatic
    fun performForSwipeEnd(view: View?, word: String?) {
        if (!word.isNullOrEmpty()) perform(view, HapticRole.SWIPE_END)
    }

    private fun perform(view: View?, role: HapticRole): Boolean {
        val constant = constantOf(role) ?: return false
        if (view == null || !view.context.prefs().getBoolean(PREF_DISTINCT_HAPTICS, DEFAULT)) return false
        if (!AudioAndHapticFeedbackManager.getInstance().mayVibrate()) return false
        view.performHapticFeedback(constant, HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING)
        return true
    }
}
