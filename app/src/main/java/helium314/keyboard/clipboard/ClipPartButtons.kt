// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.clipboard

import android.annotation.SuppressLint
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.isVisible
import helium314.keyboard.keyboard.clipboard.OnKeyEventListener
import helium314.keyboard.latin.R
import helium314.keyboard.latin.common.ColorType
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.dpToPx

/** The buttons under a clip that paste only a recognised part of it (T5). */
object ClipPartButtons {

    /** Shows the parts of [text] in [container], or hides it if there are none; null offers nothing. */
    fun show(container: LinearLayout, text: String?, clipId: Long, typeface: Typeface?, listener: OnKeyEventListener) {
        val parts = text?.let(::findClipParts).orEmpty()
        container.removeAllViews() // rows are recycled
        container.isVisible = parts.isNotEmpty()
        parts.forEach { container.addView(button(container, it.text, clipId, typeface, listener)) }
    }

    @SuppressLint("ClickableViewAccessibility") // the touch listener only plays the key feedback
    private fun button(parent: ViewGroup, part: String, clipId: Long, typeface: Typeface?, listener: OnKeyEventListener) =
        TextView(parent.context).apply {
            val colors = Settings.getValues().mColors
            fun dp(value: Int) = value.dpToPx(resources)
            text = part
            contentDescription = context.getString(R.string.clip_part_paste, part)
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
            gravity = Gravity.CENTER
            minHeight = dp(48)
            minWidth = dp(48)
            setPadding(dp(10), dp(4), dp(10), dp(4))
            setTypeface(typeface)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTextColor(colors.get(ColorType.FUNCTIONAL_KEY_TEXT))
            background = GradientDrawable().apply {
                cornerRadius = dp(8).toFloat()
                setColor(colors.get(ColorType.FUNCTIONAL_KEY_BACKGROUND))
            }
            // A child that takes the touch keeps the row from pasting the whole clip as well.
            isHapticFeedbackEnabled = false
            isSoundEffectsEnabled = false
            setOnTouchListener { _, event ->
                if (event.actionMasked == MotionEvent.ACTION_DOWN) listener.onKeyDown(clipId)
                false
            }
            setOnClickListener { listener.onPartPicked(part) }
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dp(4) }
        }
}
