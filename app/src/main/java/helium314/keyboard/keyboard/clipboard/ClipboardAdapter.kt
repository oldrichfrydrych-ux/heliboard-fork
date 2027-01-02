// SPDX-License-Identifier: GPL-3.0-only

package helium314.keyboard.keyboard.clipboard

import helium314.keyboard.panel.Spoken
import androidx.core.view.ViewCompat
import android.annotation.SuppressLint
import android.graphics.Typeface
import android.util.TypedValue
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import helium314.keyboard.clipboard.ClipAge
import helium314.keyboard.clipboard.ClipPartButtons
import helium314.keyboard.expander.ClipToSnippet
import helium314.keyboard.latin.ClipboardHistoryEntry
import helium314.keyboard.event.HapticEvent
import helium314.keyboard.latin.AudioAndHapticFeedbackManager
import helium314.keyboard.latin.ClipboardHistoryManager
import helium314.keyboard.latin.R
import helium314.keyboard.latin.common.ColorType
import helium314.keyboard.latin.settings.Settings

class ClipboardAdapter(
       val clipboardLayoutParams: ClipboardLayoutParams,
       val keyEventListener: OnKeyEventListener
) : RecyclerView.Adapter<ClipboardAdapter.ViewHolder>() {

    var clipboardHistoryManager: ClipboardHistoryManager? = null

    var pinnedIconResId = 0

    /**
     * Tactus (F8): whether an entry may offer to become a snippet, and whether a new one could
     * actually be saved. Both read once per opening of the panel by [ClipboardHistoryView] rather
     * than per bound row, since both are preference reads.
     */
    var snippetActionEnabled = false
    var snippetStoreWritable = false
    /** Tactus (T5): whether rows get buttons for the parts recognised in them. */
    var offersParts = false
    var itemBackgroundId = 0
    var itemTypeFace: Typeface? = null
    var itemTextColor = 0
    var itemTextSize = 0f

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val view = LayoutInflater.from(parent.context)
                .inflate(R.layout.clipboard_entry_key, parent, false)
        return ViewHolder(view)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        holder.setContent(getItem(position))
    }

    /** Tactus (T5): the rows shown while a search narrows the list; null shows the whole history. */
    var shownEntries: List<ClipboardHistoryEntry>? = null
    /** Tactus (T5): a row was pinned or removed here, so whoever narrows the list must read it anew. */
    var onHistoryChanged: (() -> Unit)? = null

    private fun getItem(position: Int) = shownEntries.let {
        if (it != null) it.getOrNull(position) else clipboardHistoryManager?.getHistoryEntry(position)
    }

    override fun getItemCount() = shownEntries?.size ?: clipboardHistoryManager?.getHistorySize() ?: 0

    /** Tactus (T5): by id, because a position is only right for the list it was read from. */
    fun removeEntry(clipId: Long) {
        val position = (0..<itemCount).firstOrNull { getItem(it)?.id == clipId } ?: return
        if (clipboardHistoryManager?.removeEntry(clipId) == true) {
            shownEntries = shownEntries?.filterNot { it.id == clipId }
            notifyItemRemoved(position)
            onHistoryChanged?.invoke()
        } else {
            notifyItemChanged(position) // still there, so bring the swiped row back
        }
    }

    inner class ViewHolder(
            view: View
    ) : RecyclerView.ViewHolder(view), View.OnClickListener, View.OnTouchListener, View.OnLongClickListener {

        private val pinnedIconView: ImageView
        private val contentTextView: TextView
        private val ageView: TextView
        private val contentImageView: ImageView
        private val toSnippetView: ImageView
        private val partsView: LinearLayout = view.findViewById(R.id.clipboard_entry_parts)

        init {
            view.apply {
                setOnClickListener(this@ViewHolder)
                setOnTouchListener(this@ViewHolder)
                setOnLongClickListener(this@ViewHolder)
                setBackgroundResource(itemBackgroundId)
                isHapticFeedbackEnabled = false
            }
            Settings.getValues().mColors.setBackground(view, ColorType.KEY_BACKGROUND)
            // Tactus: removing is a swipe, which a screen reader takes for itself
            Spoken.tap(view, view.context.getString(android.R.string.paste))
            ViewCompat.addAccessibilityAction(view, view.context.getString(R.string.delete)) { row, _ ->
                removeEntry(row.tag as Long)
                true
            }
            pinnedIconView = view.findViewById<ImageView>(R.id.clipboard_entry_pinned_icon).apply {
                visibility = View.GONE
                setImageResource(pinnedIconResId)
            }
            contentTextView = view.findViewById<TextView>(R.id.clipboard_entry_text_content).apply {
                typeface = itemTypeFace
                setTextColor(itemTextColor)
                setTextSize(TypedValue.COMPLEX_UNIT_PX, itemTextSize)
            }
            ageView = view.findViewById<TextView>(R.id.clipboard_entry_age).apply {
                typeface = itemTypeFace
                setTextColor(itemTextColor)
            }
            contentImageView = view.findViewById(R.id.clipboard_entry_image_content)
            clipboardLayoutParams.setItemProperties(view)
            val colors = Settings.getValues().mColors
            colors.setColor(pinnedIconView, ColorType.CLIPBOARD_PIN)
            // Tactus (F8). The click listener is on the icon rather than on the row: a child that
            // handles a touch keeps the row's own listeners from firing, so a tap here opens the
            // snippet dialog instead of also pasting the entry. It is why the icon gives no key
            // haptic either -- the row's OnTouchListener is what plays that.
            toSnippetView = view.findViewById<ImageView>(R.id.clipboard_entry_to_snippet).apply {
                setImageResource(R.drawable.ic_snippets)
                setOnClickListener { keyEventListener.onSnippetFromClip(itemView.tag as Long) }
            }
            colors.setColor(toSnippetView, ColorType.KEY_ICON)
        }

        fun setContent(historyEntry: ClipboardHistoryEntry?) {
            if (historyEntry == null) return
            itemView.tag = historyEntry.id
            Spoken.hold(itemView, itemView.context.getString(
                if (historyEntry.isPinned) R.string.tactus_spoken_unpin else R.string.tactus_spoken_pin))
            if (historyEntry.filename != null) {
                historyEntry.setImageAndDescription(contentImageView, contentTextView)
            } else {
                contentTextView.text = historyEntry.text?.take(1000) // truncate displayed text for performance reasons
            }
            ageView.text = ClipAge.of(itemView.context, historyEntry.timeStamp, historyEntry.isPinned)
            pinnedIconView.visibility = if (historyEntry.isPinned) View.VISIBLE else View.GONE
            // Tactus (F8): asked per bound row, so switching the expander off and reopening the
            // panel hides it on rows whose holders are recycled.
            toSnippetView.visibility =
                if (ClipToSnippet.offers(
                        historyEntry.text, historyEntry.filename,
                        snippetActionEnabled, snippetStoreWritable))
                    View.VISIBLE else View.GONE
            // Tactus (T5)
            ClipPartButtons.show(partsView, historyEntry.text.takeIf { offersParts && historyEntry.filename == null },
                historyEntry.id, itemTypeFace, keyEventListener)
            contentImageView.visibility = if (historyEntry.filename != null) View.VISIBLE else View.GONE
            contentTextView.visibility = if (contentTextView.text.isNullOrEmpty()) View.GONE else View.VISIBLE
        }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouch(view: View, event: MotionEvent): Boolean {
            if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                keyEventListener.onKeyDown(view.tag as Long)
            }
            return false
        }

        override fun onClick(view: View) {
            keyEventListener.onKeyUp(view.tag as Long)
        }

        override fun onLongClick(view: View): Boolean {
            AudioAndHapticFeedbackManager.getInstance().performHapticFeedback(view, HapticEvent.KEY_LONG_PRESS) // Tactus
            clipboardHistoryManager?.toggleClipPinned(view.tag as Long)
            onHistoryChanged?.invoke()
            return true
        }
    }
}
