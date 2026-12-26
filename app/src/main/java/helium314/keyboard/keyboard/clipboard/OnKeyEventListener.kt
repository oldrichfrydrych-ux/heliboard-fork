// SPDX-License-Identifier: GPL-3.0-only

package helium314.keyboard.keyboard.clipboard

interface OnKeyEventListener {

    fun onKeyDown(clipId: Long)

    fun onKeyUp(clipId: Long)

    /** Tactus (F8): the user tapped the action that turns this entry into a snippet. */
    fun onSnippetFromClip(clipId: Long)

    /** Tactus (T5): the user tapped a recognised part of an entry, which alone is to be pasted. */
    fun onPartPicked(part: String)

}