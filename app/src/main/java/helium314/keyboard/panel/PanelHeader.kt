// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.panel

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.drawable.Drawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import helium314.keyboard.event.HapticEvent
import helium314.keyboard.keyboard.KeyboardSwitcher
import helium314.keyboard.keyboard.internal.keyboard_parser.floris.KeyCode
import helium314.keyboard.latin.AudioAndHapticFeedbackManager
import helium314.keyboard.latin.R
import helium314.keyboard.latin.common.ColorType
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.dpToPx
import helium314.keyboard.keyboard.KeyboardTypeface

/**
 * The strip above a panel: the way back at its start, always the same, then what the panel is or
 * what it can be narrowed to, and what else can be done at the end.
 *
 * It takes the place of the suggestions. Where the strip is switched off it stands on top of the
 * panel instead, so there is a way back there too.
 */
@SuppressLint("ViewConstructor")
class PanelHeader(context: Context, onBack: () -> Unit) : LinearLayout(context) {

    init {
        id = R.id.panel_header
        layoutDirection = LAYOUT_DIRECTION_LTR // as the strip itself
        gravity = Gravity.CENTER_VERTICAL
        Settings.getValues().mColors.setBackground(this, ColorType.STRIP_BACKGROUND)
        addView(backButton(context, onBack))
    }

    /** What takes the room between the way back and the buttons. */
    fun setContent(view: View) = addView(view, 1, LayoutParams(0, MATCH_PARENT, 1f))

    fun addButton(icon: Int, name: String, onClick: () -> Unit) =
        addView(iconButton(context, ContextCompat.getDrawable(context, icon), name, onClick))

    fun showOver(panel: ViewGroup) {
        remove()
        val strip = KeyboardSwitcher.getInstance().stripContainer as? ViewGroup
        if (strip?.isVisible == true) strip.addView(this, ViewGroup.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        else panel.addView(this, 0,
            LayoutParams(MATCH_PARENT, resources.getDimensionPixelSize(R.dimen.config_suggestions_strip_height)))
    }

    fun remove() {
        (parent as? ViewGroup)?.removeView(this)
    }

    companion object {
        /** The smallest that is safe to tap, in dp. The strip is lower, so this is the width. */
        private const val FINGER = 48

        fun backButton(context: Context, onBack: () -> Unit): View = iconButton(
            context, ContextCompat.getDrawable(context, R.drawable.ic_arrow_back),
            context.getString(R.string.tactus_panel_back), onBack)

        fun title(context: Context, name: String): TextView = TextView(context).apply {
            KeyboardTypeface.applyToTextView(this)
            text = name
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
            gravity = Gravity.CENTER_VERTICAL
            paint.isFakeBoldText = true
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            setTextColor(Settings.getValues().mColors.get(ColorType.KEY_TEXT))
            setPadding(4.dpToPx(resources), 0, 8.dpToPx(resources), 0)
        }

        /** A word to tap, in the strip or in a panel. */
        fun textButton(context: Context, name: String, onClick: () -> Unit): TextView = title(context, name).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            gravity = Gravity.CENTER
            minWidth = FINGER.dpToPx(resources)
            setPadding(12.dpToPx(resources), 0, 12.dpToPx(resources), 0)
            layoutParams = LayoutParams(WRAP_CONTENT, MATCH_PARENT)
            onTap(this, onClick)
            Spoken.asButton(this)
        }

        fun iconButton(context: Context, icon: Drawable?, name: String, onClick: () -> Unit): View = ImageView(context).apply {
            setImageDrawable(icon?.mutate())
            isActivated = true // the colour of a key that is switched on
            Settings.getValues().mColors.setColor(this, ColorType.TOOL_BAR_KEY)
            scaleType = ImageView.ScaleType.CENTER_INSIDE // not all icons are 24 dp
            setPadding(12.dpToPx(resources), 0, 12.dpToPx(resources), 0)
            contentDescription = name
            layoutParams = LayoutParams(FINGER.dpToPx(resources), MATCH_PARENT)
            onTap(this, onClick)
            Spoken.asButton(this)
        }

        /** The feedback of a key, which follows the keyboard's settings and not the system's. */
        fun onTap(view: View, action: () -> Unit) {
            view.isHapticFeedbackEnabled = false
            view.isSoundEffectsEnabled = false
            view.setOnClickListener {
                AudioAndHapticFeedbackManager.getInstance()
                    .performHapticAndAudioFeedback(KeyCode.NOT_SPECIFIED, it, HapticEvent.KEY_PRESS)
                action()
            }
        }
    }
}
