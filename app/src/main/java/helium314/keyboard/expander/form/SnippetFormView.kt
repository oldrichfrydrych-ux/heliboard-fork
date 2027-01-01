// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.expander.form

import helium314.keyboard.panel.Spoken
import android.content.res.Resources
import android.graphics.Typeface
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import helium314.keyboard.event.HapticEvent
import helium314.keyboard.keyboard.KeyboardTypeface
import helium314.keyboard.keyboard.internal.keyboard_parser.floris.KeyCode
import helium314.keyboard.latin.AudioAndHapticFeedbackManager
import helium314.keyboard.latin.LatinIME
import helium314.keyboard.latin.R
import helium314.keyboard.latin.common.ColorType
import helium314.keyboard.latin.common.Colors
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.suggestions.SuggestionStripView
import helium314.keyboard.latin.utils.Log
import helium314.keyboard.latin.utils.dpToPx

/**
 * The strip the user fills a snippet's form in.
 *
 * It goes through the same `setExternalSuggestionView` door as the snippet chip and the clipboard
 * chip, so the main keyboard stays visible and usable underneath -- a panel replacing the keyboard
 * could not take the keystrokes the form is made of.
 *
 * Built in code rather than inflated: it changes shape with the active field (a free-text field
 * shows what has been typed, a choice field shows its options as chips), and a layout that could
 * express both would be a layout with everything in it hidden.
 *
 * The text views are plain [TextView]s. An `EditText` here would never receive a key event: an IME
 * window is `FLAG_NOT_FOCUSABLE`, which is the finding the whole design is built on -- the
 * characters arrive through [SnippetFormController] instead, from the hook in `InputLogic`.
 */
object SnippetFormView {
    private const val TAG = "SnippetFormView"

    /** The strip for the open form, or null when no form is open. */
    @JvmStatic
    fun create(latinIME: LatinIME, parent: ViewGroup): View? = try {
        if (SnippetFormController.isOpen()) build(latinIME, parent) else null
    } catch (e: Throwable) {
        // A throw here would take the suggestion strip down with it, so the form is dropped
        // rather than the keyboard: the abbreviation stays in the field, as on Cancel.
        Log.e(TAG, "building the snippet form failed, cancelling the form", e)
        SnippetFormController.cancel()
        null
    }

    private fun build(latinIME: LatinIME, parent: ViewGroup): View? {
        val colors = Settings.getValues().mColors
        val row = LinearLayout(latinIME).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        val prompt = label(latinIME, colors).apply { accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE }
        val answers = LinearLayout(latinIME).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val scroller = HorizontalScrollView(latinIME).apply {
            isHorizontalScrollBarEnabled = false
            addView(answers, ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }

        row.addView(prompt)
        row.addView(scroller, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))

        val form = SnippetFormController.current() ?: return null
        if (form.questionCount > 1) {
            row.addView(button(latinIME, colors, R.string.snippet_form_next) {
                SnippetFormController.next()
            })
        }
        row.addView(button(latinIME, colors, R.string.snippet_form_cancel) {
            SnippetFormController.cancel()
            // Nothing is inserted and the abbreviation is left as the user typed it; the strip goes
            // back to whatever it would show without a form.
            latinIME.setNeutralSuggestionStrip()
        })
        row.addView(button(latinIME, colors, R.string.snippet_form_done) {
            val result = SnippetFormController.finish()
            // Still open: a sum needs a number, and the strip already says in which field.
            if (result == null && SnippetFormController.isOpen()) return@button
            if (result != null) latinIME.insertSnippetForm(result)
            latinIME.setNeutralSuggestionStrip()
        })

        // Each keystroke is swallowed by the hook in InputLogic and never reaches the suggestion
        // pipeline, so nothing would rebuild this strip: the form redraws itself in place instead.
        render(latinIME, colors, prompt, answers)
        val render = {
            render(latinIME, colors, prompt, answers)
            // The toolbar can be pulled over an open form, which goes on taking the keys.
            if (SnippetFormController.isOpen() && !row.isShown)
                (parent as? SuggestionStripView)?.setToolbarVisibility(false)
        }
        SnippetFormController.onChanged = render
        row.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) = Unit
            override fun onViewDetachedFromWindow(v: View) {
                // The strip is rebuilt often and this view is thrown away with it; a stale callback
                // would hold on to a detached view and to this LatinIME.
                if (SnippetFormController.onChanged === render) SnippetFormController.onChanged = null
            }
        })
        return row
    }

    private fun render(
        latinIME: LatinIME,
        colors: Colors,
        prompt: TextView,
        answers: LinearLayout,
    ) {
        val form = SnippetFormController.current() ?: return
        val field = form.fields.getOrNull(form.activeIndex) ?: return
        val question = when {
            form.needsNumber -> latinIME.getString(R.string.snippet_form_number, field.label)
            field.kind == FormField.Kind.INPUT && field.label.isEmpty() ->
                // Review Focus 5: an `{input:}` with no label still has to say what it wants.
                latinIME.getString(R.string.snippet_form_unlabelled)
            field.kind == FormField.Kind.INPUT -> field.label
            // Linked choices have a name, and it says more than the general prompt.
            field.group != null -> field.group
            else -> latinIME.getString(R.string.snippet_form_unlabelled)
        }
        // Set again it would be read out again, at every letter of the answer.
        if (!TextUtils.equals(prompt.text, question)) prompt.text = question
        answers.removeAllViews()
        when (field.kind) {
            FormField.Kind.INPUT -> {
                val typed = TextView(latinIME).apply {
                    KeyboardTypeface.applyToTextView(this)
                    setTextColor(colors.get(ColorType.KEY_TEXT))
                    text = form.answers.getOrNull(form.activeIndex).orEmpty()
                    if (form.isPrefilled) {
                        // Looks like a chip because it behaves like one: typing replaces it whole,
                        // and a tap keeps it so that typing adds to it.
                        asChip(this, colors) { SnippetFormController.keep() }
                    }
                }
                answers.addView(typed)
            }
            FormField.Kind.CHOICE -> form.options.forEachIndexed { i, choice ->
                answers.addView(chip(latinIME, colors, choice) { SnippetFormController.choose(i) })
            }
        }
    }

    private fun label(latinIME: LatinIME, colors: Colors) =
        TextView(latinIME).apply {
            KeyboardTypeface.applyToTextView(this)
            setTextColor(colors.get(ColorType.KEY_TEXT))
            setTypeface(typeface, Typeface.BOLD)
            // A long label must not push the answer and Done off the strip.
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            maxWidth = (resources.displayMetrics.widthPixels * 0.4f).toInt()
            val pad = (resources.displayMetrics.density * 6).toInt()
            setPadding(pad, 0, pad, 0)
        }

    /**
     * One option of a `{choice:}` field.
     *
     * An empty alternative gets an empty chip on purpose: the spec reads it as "leave this out",
     * and a chip with no text is still a chip the user can see and tap.
     */
    private fun chip(
        latinIME: LatinIME,
        colors: Colors,
        text: String,
        onTap: () -> Unit,
    ) = TextView(latinIME).apply {
        KeyboardTypeface.applyToTextView(this)
        this.text = text
        if (text.isEmpty()) contentDescription = latinIME.getString(R.string.tactus_spoken_leave_out)
        setTextColor(colors.get(ColorType.KEY_TEXT))
        asChip(this, colors, onTap)
    }

    private fun asChip(view: TextView, colors: Colors, onTap: () -> Unit) = view.apply {
        val padX = (resources.displayMetrics.density * 10).toInt()
        val padY = (resources.displayMetrics.density * 4).toInt()
        setPadding(padX, padY, padX, padY)
        gravity = Gravity.CENTER
        minWidth = finger(resources)
        // The same shape and token the snippet and clipboard chips use: the three are siblings in the strip.
        setBackgroundResource(R.drawable.clipboard_suggestion_background)
        colors.setBackground(this, ColorType.CLIPBOARD_SUGGESTION_BACKGROUND)
        setOnClickListener { tapped(it, onTap) }
        Spoken.asButton(this)
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT
        ).apply { marginEnd = padY }
    }

    private fun button(
        latinIME: LatinIME,
        colors: Colors,
        textId: Int,
        onTap: () -> Unit,
    ) = TextView(latinIME).apply {
        KeyboardTypeface.applyToTextView(this)
        setText(textId)
        setTextColor(colors.get(ColorType.KEY_TEXT))
        val pad = (resources.displayMetrics.density * 8).toInt()
        setPadding(pad, 0, pad, 0)
        gravity = Gravity.CENTER
        minWidth = finger(resources)
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT
        )
        setOnClickListener { tapped(it, onTap) }
        Spoken.asButton(this)
    }

    /** The least width of what is tapped. The height is all that the strip has. */
    private fun finger(resources: Resources) = 48.dpToPx(resources)

    private fun tapped(view: View, onTap: () -> Unit) {
        AudioAndHapticFeedbackManager.getInstance()
            .performHapticAndAudioFeedback(KeyCode.NOT_SPECIFIED, view, HapticEvent.KEY_PRESS)
        onTap()
    }
}
