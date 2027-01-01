// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.clipboard

import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.accessibility.AccessibilityManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.getSystemService
import androidx.core.graphics.ColorUtils
import helium314.keyboard.keyboard.KeyboardTypeface
import helium314.keyboard.latin.R
import helium314.keyboard.latin.common.ColorType
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.dpToPx
import helium314.keyboard.panel.PanelHeader
import helium314.keyboard.theming.Readable

/** "Removed" and "Put back" at the bottom of [host], for a few seconds after clips were removed. */
class UndoBar(private val host: FrameLayout, private val onPutBack: () -> Unit = { }) {

    private var bar: View? = null
    private val handler = Handler(Looper.getMainLooper())

    /** Offers what [RemovedClips] holds from here on, until [stop]. */
    fun start() {
        RemovedClips.onHeld = ::show
    }

    fun stop() {
        RemovedClips.onHeld = null
        hide()
    }

    private fun show(count: Int) {
        takeDown()
        bar = build(count).also {
            host.addView(it)
            handler.postDelayed(::hide, time(it))
        }
    }

    private fun hide() {
        takeDown()
        RemovedClips.forget()
    }

    private fun takeDown() {
        handler.removeCallbacksAndMessages(null)
        bar?.let(host::removeView)
        bar = null
    }

    /** Longer for those who have asked the system for more time to read. */
    private fun time(view: View): Long {
        val manager = view.context.getSystemService<AccessibilityManager>()
        return if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || manager == null) TIME.toLong()
        else manager.getRecommendedTimeoutMillis(TIME, AccessibilityManager.FLAG_CONTENT_CONTROLS or AccessibilityManager.FLAG_CONTENT_TEXT).toLong()
    }

    private fun build(count: Int): View {
        val context = host.context
        val colors = Settings.getValues().mColors
        // The colours of the keyboard the other way round, so it cannot be taken for one more clip.
        val fill = ColorUtils.setAlphaComponent(colors.get(ColorType.KEY_TEXT), 0xFF)
        val message = TextView(context).apply {
            KeyboardTypeface.applyToTextView(this)
            text = if (count == 1) context.getString(R.string.tactus_clip_removed)
                else context.resources.getQuantityString(R.plurals.tactus_clips_removed, count, count)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setTextColor(Readable.blackOrWhite(fill))
            gravity = Gravity.CENTER_VERTICAL
            isSingleLine = true
        }
        val button = PanelHeader.textButton(context, context.getString(R.string.tactus_clip_put_back)) {
            takeDown()
            RemovedClips.putBack()
            onPutBack()
        }
        button.setTextColor(Readable.asText(colors.get(ColorType.ACTION_KEY_BACKGROUND), fill))
        return LinearLayout(context).apply {
            id = R.id.undo_bar
            background = GradientDrawable().apply {
                cornerRadius = 12.dpToPx(resources).toFloat()
                color = ColorStateList.valueOf(fill)
            }
            isClickable = true // a tap beside the button must not reach the clip underneath
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            setPadding(16.dpToPx(resources), 0, 6.dpToPx(resources), 0)
            addView(message, LinearLayout.LayoutParams(0, MATCH_PARENT, 1f))
            addView(button)
            val margin = 8.dpToPx(resources)
            layoutParams = FrameLayout.LayoutParams(MATCH_PARENT, 48.dpToPx(resources), Gravity.BOTTOM)
                .apply { setMargins(margin, margin, margin, margin) }
        }
    }

    private companion object {
        const val TIME = 6000
    }
}
