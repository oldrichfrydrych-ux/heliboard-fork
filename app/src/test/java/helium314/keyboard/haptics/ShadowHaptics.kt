// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.haptics

import android.view.HapticFeedbackConstants
import android.view.View
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowView

/** Robolectric records only the call without flags, and the keyboard uses the one with them. Like
 *  Android, it feels nothing on a view that has its feedback switched off, unless told to. */
@Implements(View::class)
class ShadowHaptics : ShadowView() {
    var felt = -1
    var flags = 0
    val all = mutableListOf<Int>()

    @Implementation
    fun performHapticFeedback(feedbackConstant: Int, flags: Int): Boolean {
        if (!realView.isHapticFeedbackEnabled && flags and HapticFeedbackConstants.FLAG_IGNORE_VIEW_SETTING == 0) return false
        felt = feedbackConstant
        this.flags = flags
        all += feedbackConstant
        return true
    }
}
