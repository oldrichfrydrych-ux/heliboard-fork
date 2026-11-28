// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.expander.panel

import android.annotation.SuppressLint
import android.graphics.Typeface
import android.util.TypedValue
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import helium314.keyboard.expander.Snippet
import helium314.keyboard.keyboard.clipboard.ClipboardLayoutParams
import helium314.keyboard.latin.R
import helium314.keyboard.latin.common.ColorType
import helium314.keyboard.latin.settings.Settings

/**
 * The rows of the snippets panel: a trigger and the one-line preview of what it inserts.
 *
 * Reuses [ClipboardLayoutParams] for item margins so rows sit on the same grid as the clipboard
 * panel's, and takes its colours and typeface from the keyboard's own draw params, so a theme
 * applies without this class knowing anything about themes.
 */
class SnippetsAdapter(
    private val layoutParams: ClipboardLayoutParams,
    private val onTapped: (Snippet) -> Unit,
) : RecyclerView.Adapter<SnippetsAdapter.ViewHolder>() {

    @SuppressLint("NotifyDataSetChanged") // the whole list is replaced at once, on open
    var rows: List<PanelRow> = emptyList()
        set(value) {
            field = value
            notifyDataSetChanged()
        }

    var itemBackgroundId = 0
    var itemTypeFace: Typeface? = null
    var itemTextColor = 0
    var itemTextSize = 0f

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val view = LayoutInflater.from(parent.context).inflate(R.layout.snippet_entry_key, parent, false)
        return ViewHolder(view)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) = holder.setContent(rows[position])

    override fun getItemCount() = rows.size

    inner class ViewHolder(view: View) : RecyclerView.ViewHolder(view), View.OnClickListener {
        private val triggerView: TextView
        private val previewView: TextView

        init {
            view.apply {
                setOnClickListener(this@ViewHolder)
                setBackgroundResource(itemBackgroundId)
                isHapticFeedbackEnabled = false
            }
            Settings.getValues().mColors.setBackground(view, ColorType.KEY_BACKGROUND)
            triggerView = view.findViewById<TextView>(R.id.snippet_entry_trigger).apply {
                typeface = itemTypeFace
                setTextColor(itemTextColor)
                setTextSize(TypedValue.COMPLEX_UNIT_PX, itemTextSize)
            }
            previewView = view.findViewById<TextView>(R.id.snippet_entry_preview).apply {
                typeface = itemTypeFace
                setTextColor(itemTextColor)
                // smaller than the trigger: the trigger is what you are looking for, the preview
                // only confirms you found it
                setTextSize(TypedValue.COMPLEX_UNIT_PX, itemTextSize * 0.8f)
            }
            layoutParams.setItemProperties(view)
        }

        fun setContent(row: PanelRow) {
            itemView.tag = row.snippet
            triggerView.text = row.snippet.trigger
            previewView.text = row.preview
            previewView.visibility = if (row.preview.isEmpty()) View.GONE else View.VISIBLE
        }

        @Suppress("UNCHECKED_CAST")
        override fun onClick(view: View) {
            onTapped(view.tag as Snippet)
        }
    }
}
