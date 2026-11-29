// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.expander.chip

import android.text.InputType
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import helium314.keyboard.event.HapticEvent
import helium314.keyboard.expander.SnippetStore
import helium314.keyboard.expander.resolvePlaceholders
import helium314.keyboard.keyboard.internal.KeyboardIconsSet
import helium314.keyboard.keyboard.internal.keyboard_parser.floris.KeyCode
import helium314.keyboard.latin.AudioAndHapticFeedbackManager
import helium314.keyboard.latin.LatinIME
import helium314.keyboard.latin.common.ColorType
import helium314.keyboard.latin.databinding.SnippetSuggestionBinding
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.InputTypeUtils
import helium314.keyboard.latin.utils.Log
import helium314.keyboard.latin.utils.ToolbarKey
import helium314.keyboard.keyboard.KeyboardTypeface
import java.util.Locale

/**
 * The snippet chip as it appears in the suggestion strip.
 *
 * Built the way `ClipboardHistoryManager.getClipboardSuggestionView` builds its own, and handed to
 * the strip through the same `setExternalSuggestionView` door. That is what keeps the chip out of
 * the suggestion pipeline entirely: it is our view with our click listener, so a snippet can never
 * become an autocorrect candidate.
 */
object SnippetChipView {
    private const val TAG = "SnippetChipView"

    /**
     * The chip to show now, or null if there is nothing to offer.
     *
     * Refused where an expansion would be refused — the expander switched off, a password field —
     * because unlike a tap in the panel, a chip appears without being asked for.
     */
    @JvmStatic
    fun create(latinIME: LatinIME, parent: ViewGroup): View? = try {
        buildChip(latinIME, parent)
    } catch (e: Throwable) {
        Log.e(TAG, "building the snippet chip failed, showing none", e)
        null
    }

    private fun buildChip(latinIME: LatinIME, parent: ViewGroup): View? {
        if (!SnippetStore.isEnabled(latinIME)) return null
        val inputType = latinIME.currentInputEditorInfo?.inputType ?: InputType.TYPE_NULL
        if (InputTypeUtils.isAnyPasswordInputType(inputType)) return null
        val snippet = SnippetChip.match(latinIME.snippetQuery(), SnippetStore.getAll(latinIME))
            ?: return null

        val binding = SnippetSuggestionBinding.inflate(LayoutInflater.from(latinIME), parent, false)
        val textView = binding.snippetSuggestionText
        KeyboardTypeface.applyToTextView(textView)
        textView.text = SnippetChip.labelFor(snippet) { resolvePlaceholders(it, latinIME) }

        val icon = KeyboardIconsSet.instance.getIconDrawable(ToolbarKey.SNIPPETS.name.lowercase(Locale.US))
        icon?.setBounds(0, 0, textView.lineHeight, textView.lineHeight) // scale the icon to the text
        textView.setCompoundDrawablesRelative(icon, null, null, null)

        val colors = Settings.getValues().mColors
        textView.setTextColor(colors.get(ColorType.KEY_TEXT))
        // the same token the clipboard chip's icon uses: the two are siblings in the strip
        icon?.let { colors.setColor(it, ColorType.CLIPBOARD_SUGGESTION_ICON) }

        textView.setOnClickListener {
            AudioAndHapticFeedbackManager.getInstance()
                .performHapticAndAudioFeedback(KeyCode.NOT_SPECIFIED, it, HapticEvent.KEY_PRESS)
            latinIME.insertSnippet(snippet)
        }
        return binding.root
    }
}
