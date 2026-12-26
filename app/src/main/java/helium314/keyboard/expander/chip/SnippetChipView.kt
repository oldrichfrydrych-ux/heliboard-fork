// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.expander.chip

import android.text.InputType
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import helium314.keyboard.event.HapticEvent
import helium314.keyboard.expander.SnippetApps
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
    /**
     * @param whileTyping true at the call site that runs while a word is composing, where a chip
     * costs the strip its dictionary suggestions and so is only offered for a query carrying
     * punctuation. False where the strip is free anyway.
     */
    @JvmStatic
    fun create(latinIME: LatinIME, parent: ViewGroup, whileTyping: Boolean): View? = try {
        buildChip(latinIME, parent, whileTyping)
    } catch (e: Throwable) {
        Log.e(TAG, "building the snippet chip failed, showing none", e)
        null
    }

    private fun buildChip(latinIME: LatinIME, parent: ViewGroup, whileTyping: Boolean): View? {
        if (!SnippetStore.isEnabled(latinIME)) return null
        val snippets = SnippetStore.getAll(latinIME)
        // Nothing stored means nothing to offer, and asking before reading any text keeps this
        // off the keystroke path for everyone who does not use the feature.
        if (snippets.isEmpty()) return null
        val usable = SnippetApps.here(latinIME, snippets)
        if (usable.isEmpty()) return null
        val inputType = latinIME.currentInputEditorInfo?.inputType ?: InputType.TYPE_NULL
        if (InputTypeUtils.isAnyPasswordInputType(inputType)) return null
        // With a selection there is no query — see TextExpanderController.panelQuery — so a chip
        // cannot appear over one, and the strip stays free for the copy and cut keys.
        val query = latinIME.snippetQuery()
        val snippet = (if (whileTyping) SnippetChip.matchWhileTyping(query, usable)
        else SnippetChip.match(query, usable)) ?: return null

        val binding = SnippetSuggestionBinding.inflate(LayoutInflater.from(latinIME), parent, false)
        val textView = binding.snippetSuggestionText
        KeyboardTypeface.applyToTextView(textView)
        // As in the panel: the list so a nested snippet previews resolved, and no selection, since
        // a chip cannot appear over one.
        textView.text = SnippetChip.labelFor(snippet) {
            resolvePlaceholders(it, latinIME, snippets = snippets)
        }

        // getNewDrawable, not getIconDrawable: the latter hands out the cached instance that keys
        // also draw, and both setBounds and the tint below mutate it.
        val icon = KeyboardIconsSet.instance.getNewDrawable(ToolbarKey.SNIPPETS.name, latinIME)
        icon?.setBounds(0, 0, textView.lineHeight, textView.lineHeight) // scale the icon to the text
        textView.setCompoundDrawablesRelative(icon, null, null, null)

        val colors = Settings.getValues().mColors
        textView.setTextColor(colors.get(ColorType.KEY_TEXT))
        // the same tokens the clipboard chip uses: the two are siblings in the strip. The
        // background drawable is a hardcoded white pill, so the tint is the only thing that makes
        // it theme-aware — without it the label is white on white in any dark theme.
        colors.setBackground(binding.root, ColorType.CLIPBOARD_SUGGESTION_BACKGROUND)
        icon?.let { colors.setColor(it, ColorType.CLIPBOARD_SUGGESTION_ICON) }

        textView.setOnClickListener {
            // Ask again rather than trusting what was captured: in a field whose strip is not
            // updated, this chip can outlive the text it was built for.
            val offered = SnippetApps.here(latinIME, SnippetStore.getAll(latinIME))
            if (!SnippetChip.stillOffers(snippet, latinIME.snippetQuery(), offered)) {
                return@setOnClickListener
            }
            AudioAndHapticFeedbackManager.getInstance()
                .performHapticAndAudioFeedback(KeyCode.NOT_SPECIFIED, it, HapticEvent.KEY_PRESS)
            latinIME.insertSnippet(snippet)
        }
        return binding.root
    }
}
