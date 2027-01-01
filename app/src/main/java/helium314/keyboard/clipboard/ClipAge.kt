// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.clipboard

import android.content.Context
import android.text.format.DateUtils
import helium314.keyboard.latin.R

/** The small line under a clip. */
object ClipAge {
    fun of(context: Context, timeStamp: Long, isPinned: Boolean, now: Long = System.currentTimeMillis()): CharSequence = when {
        isPinned -> context.getString(R.string.tactus_clip_pinned)
        now - timeStamp < DateUtils.MINUTE_IN_MILLIS -> context.getString(R.string.tactus_clip_now)
        else -> DateUtils.getRelativeTimeSpanString(timeStamp, now, DateUtils.MINUTE_IN_MILLIS)
    }
}
