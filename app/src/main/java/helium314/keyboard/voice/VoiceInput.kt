// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.voice

import android.content.Context
import android.view.inputmethod.InputMethodManager
import helium314.keyboard.latin.R

/**
 * Which app the microphone key opens.
 *
 * Tactus recognises no speech itself: the key switches to the first voice keyboard turned on in the
 * system, see `RichInputMethodManager.switchToShortcutIme`. That reads the same list as this does, so
 * the first name here is the one the key opens.
 */
object VoiceInput {
    /** The names of the voice keyboards that are turned on, in the order the key considers them. */
    private fun enabledKeyboards(context: Context): List<String> {
        val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        return imm.shortcutInputMethodsAndSubtypes.filterValues { it.isNotEmpty() }.keys.map {
            it.loadLabel(context.packageManager)?.toString()?.ifBlank { null } ?: it.packageName
        }
    }

    /** What the key does now, or why it is hidden. */
    fun describe(context: Context): String {
        val names = enabledKeyboards(context)
        if (names.isEmpty()) return context.getString(R.string.voice_input_none)
        val opens = context.getString(R.string.voice_input_opens, names.first())
        if (names.size == 1) return opens
        return opens + "\n" + context.getString(R.string.voice_input_others, names.drop(1).joinToString(", "))
    }
}
