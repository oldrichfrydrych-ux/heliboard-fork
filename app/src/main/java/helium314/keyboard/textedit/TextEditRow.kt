// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.textedit

import helium314.keyboard.panel.Spoken
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.isVisible
import helium314.keyboard.event.HapticEvent
import helium314.keyboard.keyboard.KeyboardTypeface
import helium314.keyboard.keyboard.internal.keyboard_parser.floris.KeyCode
import helium314.keyboard.latin.AudioAndHapticFeedbackManager
import helium314.keyboard.latin.LatinIME
import helium314.keyboard.latin.R
import helium314.keyboard.latin.common.ColorType
import helium314.keyboard.latin.common.Constants.NOT_A_COORDINATE
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.suggestions.SuggestionStripView
import helium314.keyboard.latin.utils.InputTypeUtils
import helium314.keyboard.latin.utils.Log
import helium314.keyboard.latin.utils.ToolbarMode
import helium314.keyboard.latin.utils.dpToPx

/**
 * The buttons that edit the selected text, in place of the suggestions (T8).
 *
 * Goes through the strip's `setExternalSuggestionView`, as the snippet form does, so the keyboard
 * underneath stays usable. The strip asks for it anew whenever it redraws.
 */
object TextEditRow {
    private const val TAG = "TextEditRow"

    private var isShown = false
    private var cameFromToolbar = false
    private var hadArrow = false
    private var shownFor = false // whether there was a selection
    private var scrolledTo = 0

    /** Puts the row into [strip] if it is open, and returns whether it did. */
    @JvmStatic fun show(latinIME: LatinIME, strip: SuggestionStripView): Boolean {
        val toolbar = strip.findViewById<View>(R.id.toolbar_container)
        // It opens the toolbar, and beside the arrow that closes the row it is one arrow too many.
        val arrow = strip.findViewById<View>(R.id.suggestions_strip_toolbar_key)
        if (!TextEditing.isOpen) {
            // Where the toolbar is all there is, nothing else would bring it back.
            if (isShown && Settings.getValues().mToolbarMode == ToolbarMode.TOOLBAR_KEYS) strip.setToolbarVisibility(true)
            if (isShown) arrow.isVisible = hadArrow
            isShown = false
            scrolledTo = 0
            return false
        }
        val row = try {
            build(latinIME, strip)
        } catch (e: Exception) { // better no row than no suggestions
            Log.e(TAG, "building the row failed", e)
            TextEditing.close()
            return false
        }
        if (!isShown) {
            cameFromToolbar = toolbar.isVisible
            hadArrow = arrow.isVisible
        }
        strip.setExternalSuggestionView(row, false)
        strip.setToolbarVisibility(false) // the key was in the toolbar, which covers the row
        arrow.isVisible = false
        isShown = true
        return true
    }

    /** Redraws the row when text has been selected, or no longer is. */
    @JvmStatic fun onSelectionChanged(latinIME: LatinIME) {
        if (!TextEditing.isOpen) return
        latinIME.mHandler.post { // once the keyboard knows of the new selection
            if (TextEditing.isOpen && latinIME.inputLogic.mConnection.hasSelection() != shownFor)
                latinIME.setNeutralSuggestionStrip()
        }
    }

    private fun build(latinIME: LatinIME, strip: SuggestionStripView): View {
        val connection = latinIME.inputLogic.mConnection
        shownFor = connection.hasSelection()
        val row = LinearLayout(latinIME).apply {
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT)
        }
        row.addView(ImageView(latinIME).apply {
            setImageResource(R.drawable.ic_arrow_back)
            Settings.getValues().mColors.setColor(this, ColorType.TOOL_BAR_KEY)
            scaleType = ImageView.ScaleType.CENTER
            contentDescription = latinIME.getString(R.string.text_edit_close)
            onTap(this) {
                TextEditing.close()
                latinIME.setNeutralSuggestionStrip()
                if (cameFromToolbar) strip.setToolbarVisibility(true)
            }
        }, LinearLayout.LayoutParams(48.dpToPx(latinIME.resources), MATCH_PARENT))

        val inputType = latinIME.currentInputEditorInfo?.inputType ?: 0
        val hint = when {
            InputTypeUtils.isAnyPasswordInputType(inputType) -> R.string.text_edit_password
            !shownFor -> null
            connection.expectedSelectionEnd - connection.expectedSelectionStart > TextEditing.MOST_CHARS -> R.string.text_edit_too_long
            else -> null
        }
        val content = when {
            hint != null -> label(latinIME, latinIME.getString(hint))
            shownFor -> buttons(latinIME)
            else -> selecting(latinIME)
        }
        row.addView(content, LinearLayout.LayoutParams(0, MATCH_PARENT, 1f))
        if (hint == R.string.text_edit_too_long) row.addView(copyButton(latinIME))
        if (TextEditing.canUndo && hint != R.string.text_edit_password)
            row.addView(button(latinIME, latinIME.getString(R.string.undo)) { press(latinIME, KeyCode.UNDO) })
        return row
    }

    private fun buttons(latinIME: LatinIME): View {
        val list = LinearLayout(latinIME)
        fun edit(change: ((String) -> String)?) {
            latinIME.inputLogic.editSelectedText(change)
            latinIME.setNeutralSuggestionStrip()
        }
        list.addView(button(latinIME, "Aa") { edit(null) }
            .apply { contentDescription = latinIME.getString(R.string.text_edit_case) })
        list.addView(button(latinIME, latinIME.getString(R.string.text_edit_accents)) { edit(::withoutAccents) })
        list.addView(button(latinIME, latinIME.getString(R.string.text_edit_spaces)) { edit(::withTidySpaces) })
        list.addView(copyButton(latinIME))
        for (app in SendTo.entries) {
            if (!app.isInstalled(latinIME)) continue
            list.addView(iconButton(latinIME, app.icon, latinIME.getString(app.label)) {
                val text = TextEditing.selection(latinIME.inputLogic.mConnection) ?: return@iconButton
                app.intent(latinIME, text)?.let(latinIME::startActivity)
            })
        }
        return scrolling(latinIME, list).apply {
            post { scrollTo(scrolledTo, 0) } // each edit draws the row anew
            setOnScrollChangeListener { _, x, _, _, _ -> scrolledTo = x }
        }
    }

    /** What there is to do while nothing is selected. */
    private fun selecting(latinIME: LatinIME): View {
        val list = LinearLayout(latinIME)
        list.addView(button(latinIME, latinIME.getString(R.string.tactus_edit_word)) { latinIME.inputLogic.selectAtCursor(::wordAt) })
        list.addView(button(latinIME, latinIME.getString(R.string.tactus_edit_sentence)) { latinIME.inputLogic.selectAtCursor(::sentenceAt) })
        list.addView(button(latinIME, latinIME.getString(R.string.tactus_edit_all)) { press(latinIME, KeyCode.CLIPBOARD_SELECT_ALL) })
        list.addView(button(latinIME, latinIME.getString(android.R.string.paste)) { press(latinIME, KeyCode.CLIPBOARD_PASTE) })
        return scrolling(latinIME, list)
    }

    private fun copyButton(latinIME: LatinIME) =
        button(latinIME, latinIME.getString(android.R.string.copy)) { press(latinIME, KeyCode.CLIPBOARD_COPY) }

    private fun press(latinIME: LatinIME, code: Int) = latinIME.onCodeInput(code, NOT_A_COORDINATE, NOT_A_COORDINATE, false)

    private fun scrolling(latinIME: LatinIME, list: View) = HorizontalScrollView(latinIME).apply {
        isHorizontalScrollBarEnabled = false
        addView(list, WRAP_CONTENT, MATCH_PARENT)
    }

    private fun label(latinIME: LatinIME, name: String) = TextView(latinIME).apply {
        KeyboardTypeface.applyToTextView(this)
        text = name
        isSingleLine = true
        setTextColor(Settings.getValues().mColors.get(ColorType.KEY_TEXT))
        val padding = 14.dpToPx(resources)
        setPadding(padding, 0, padding, 0)
        gravity = Gravity.CENTER_VERTICAL
    }

    private fun button(latinIME: LatinIME, name: String, action: () -> Unit) =
        label(latinIME, name).also { makeButton(it, action) }

    private fun iconButton(latinIME: LatinIME, icon: Int, name: String, action: () -> Unit) = ImageView(latinIME).apply {
        setImageResource(icon)
        Settings.getValues().mColors.setColor(this, ColorType.KEY_TEXT)
        scaleType = ImageView.ScaleType.CENTER
        contentDescription = name
        val padding = 14.dpToPx(resources)
        setPadding(padding, 0, padding, 0)
        makeButton(this, action)
    }

    private fun makeButton(view: View, action: () -> Unit) {
        view.setBackgroundResource(R.drawable.clipboard_suggestion_background)
        Settings.getValues().mColors.setBackground(view, ColorType.CLIPBOARD_SUGGESTION_BACKGROUND)
        view.layoutParams = LinearLayout.LayoutParams(WRAP_CONTENT, MATCH_PARENT)
        view.minimumWidth = 48.dpToPx(view.resources)
        onTap(view, action)
    }

    private fun onTap(view: View, action: () -> Unit) {
        view.isHapticFeedbackEnabled = false
        view.isSoundEffectsEnabled = false
        Spoken.asButton(view)
        view.setOnClickListener {
            AudioAndHapticFeedbackManager.getInstance()
                .performHapticAndAudioFeedback(KeyCode.NOT_SPECIFIED, it, HapticEvent.KEY_PRESS)
            action()
        }
    }
}
