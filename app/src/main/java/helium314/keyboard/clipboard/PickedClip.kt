// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.clipboard

import android.os.SystemClock
import android.view.inputmethod.EditorInfo

/**
 * Carries the clip chosen in the search window back to the field the search was opened from.
 *
 * In memory and by id: the emoji search sends its choice in a broadcast that is also logged, and a
 * clip must reach neither. The first other field to start ends it, so a clip chosen for one field
 * can never turn up in another.
 */
object PickedClip {

    /** Marks the search's own field, whose starting says nothing about where the user went. */
    const val SEARCH_FIELD = "helium314.keyboard.clipboard.search"

    /** The original field is back within moments; a clip waiting longer is not wanted any more. */
    private const val MAX_AGE_MILLIS = 5_000L

    var clock: () -> Long = SystemClock::elapsedRealtime

    private data class Field(val app: String?, val id: Int, val inputType: Int)

    private var origin: Field? = null
    private var picked: Long? = null
    private var pickedAt = 0L

    fun searchOpened(field: EditorInfo?) {
        origin = identify(field)
        picked = null
    }

    fun pick(clipId: Long) {
        picked = clipId
        pickedAt = clock()
    }

    /** The clip to paste into [field], which has just started; at most once per choice. */
    fun takeFor(field: EditorInfo?): Long? {
        if (field?.privateImeOptions == SEARCH_FIELD) return null
        val clip = picked ?: return null
        picked = null
        return clip.takeIf { origin != null && origin == identify(field) && clock() - pickedAt <= MAX_AGE_MILLIS }
    }

    private fun identify(field: EditorInfo?) = field?.let { Field(it.packageName, it.fieldId, it.inputType) }
}
