// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.expander.panel

import helium314.keyboard.panel.Spoken
import android.annotation.SuppressLint
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.RippleDrawable
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.drawable.toDrawable
import androidx.recyclerview.widget.RecyclerView
import helium314.keyboard.expander.Snippet
import helium314.keyboard.latin.R
import helium314.keyboard.latin.common.ColorType
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.panel.PanelHeader

/**
 * The rows of the snippets panel: what a snippet is called, one line of what it inserts, and a
 * pencil that opens it in the editor.
 *
 * Flat rows with a line between them, so that four fit where two cards did.
 */
@SuppressLint("ClickableViewAccessibility") // onClick does the work; onTouch only feeds back
class SnippetsAdapter(
    private val onTapped: (Snippet) -> Unit,
    private val onEdit: (Snippet) -> Unit,
    private val onPressed: () -> Unit,
) : RecyclerView.Adapter<SnippetsAdapter.ViewHolder>() {

    @SuppressLint("NotifyDataSetChanged") // the whole list is replaced at once, on open
    var rows: List<PanelRow> = emptyList()
        set(value) {
            field = value
            notifyDataSetChanged()
        }

    var itemTypeFace: Typeface? = null
    var itemTextColor = 0

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val view = LayoutInflater.from(parent.context).inflate(R.layout.snippet_entry_key, parent, false)
        return ViewHolder(view)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) = holder.setContent(rows[position])

    override fun getItemCount() = rows.size

    inner class ViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        private val dimColor = ColorUtils.setAlphaComponent(itemTextColor, 0xB3)
        private val triggerView = view.findViewById<TextView>(R.id.snippet_entry_trigger).apply {
            typeface = itemTypeFace
            setTextColor(dimColor)
        }
        private val previewView = view.findViewById<TextView>(R.id.snippet_entry_preview).apply {
            typeface = itemTypeFace
            setTextColor(dimColor)
        }

        private val pencil = view.findViewById<ImageView>(R.id.snippet_entry_edit)

        init {
            val pressed = ColorStateList.valueOf(ColorUtils.setAlphaComponent(itemTextColor, 0x33))
            view.background = RippleDrawable(pressed, null, Color.WHITE.toDrawable())
            view.isHapticFeedbackEnabled = false
            view.setOnClickListener { onTapped(rows[bindingAdapterPosition].snippet) }
            view.setOnTouchListener { _, event ->
                if (event.actionMasked == MotionEvent.ACTION_DOWN) onPressed()
                false // the click listener still gets it
            }
            view.findViewById<View>(R.id.snippet_entry_line)
                .setBackgroundColor(ColorUtils.setAlphaComponent(itemTextColor, 0x26))
            Spoken.tap(view, view.context.getString(R.string.tactus_insert_confirm))
            pencil.apply {
                isActivated = true
                Spoken.asButton(this)
                Settings.getValues().mColors.setColor(this, ColorType.TOOL_BAR_KEY)
                PanelHeader.onTap(this) { onEdit(rows[bindingAdapterPosition].snippet) }
            }
        }

        fun setContent(row: PanelRow) {
            // The name stands beside the trigger, never instead of it: the trigger is what has to
            // be typed, and hiding it would make the panel useless for learning one's own snippets.
            val snippet = row.snippet
            val title = SpannableStringBuilder(snippet.name.ifEmpty { snippet.trigger })
            title.setSpan(StyleSpan(Typeface.BOLD), 0, title.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            title.setSpan(ForegroundColorSpan(itemTextColor), 0, title.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            if (snippet.name.isNotEmpty()) title.append("  ").append(snippet.trigger)
            triggerView.text = title
            previewView.text = row.preview
            pencil.contentDescription = itemView.context.getString(
                R.string.tactus_spoken_edit, snippet.name.ifEmpty { snippet.trigger })
            previewView.visibility = if (row.preview.isEmpty()) View.GONE else View.VISIBLE
        }
    }
}
