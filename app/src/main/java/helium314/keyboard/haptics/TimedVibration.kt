// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.haptics

import android.media.AudioAttributes
import android.os.Build
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator

/** A vibration of a length the user chose, which Android is told is the answer to a touch. Without
 *  that it is a vibration of no known kind, and the phone's setting for touch does not hold for it. */
object TimedVibration {
    @JvmStatic
    fun vibrate(vibrator: Vibrator, milliseconds: Long) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            @Suppress("DEPRECATION") vibrator.vibrate(milliseconds)
            return
        }
        val effect = VibrationEffect.createOneShot(milliseconds, VibrationEffect.DEFAULT_AMPLITUDE)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            vibrator.vibrate(effect, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_TOUCH))
        } else {
            val touch = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION).build()
            @Suppress("DEPRECATION") vibrator.vibrate(effect, touch)
        }
    }
}
