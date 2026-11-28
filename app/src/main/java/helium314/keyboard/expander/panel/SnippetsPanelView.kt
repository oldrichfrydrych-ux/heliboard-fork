// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.expander.panel

import android.annotation.SuppressLint
import android.content.Context
import android.util.AttributeSet
import android.util.TypedValue
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import helium314.keyboard.expander.Snippet
import helium314.keyboard.expander.SnippetStore
import helium314.keyboard.expander.resolvePlaceholders
import helium314.keyboard.keyboard.KeyboardActionListener
import helium314.keyboard.keyboard.KeyboardElement
import helium314.keyboard.keyboard.KeyboardLayoutSet
import helium314.keyboard.keyboard.KeyboardTypeface
import helium314.keyboard.keyboard.MainKeyboardView
import helium314.keyboard.keyboard.PointerTracker
import helium314.keyboard.keyboard.clipboard.ClipboardLayoutParams
import helium314.keyboard.keyboard.internal.KeyDrawParams
import helium314.keyboard.keyboard.internal.KeyVisualAttributes
import helium314.keyboard.keyboard.internal.keyboard_parser.floris.KeyCode
import helium314.keyboard.latin.LatinIME
import helium314.keyboard.latin.R
import helium314.keyboard.latin.common.Constants
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.ResourceUtils

/**
 * The snippets panel: the keyboard's own list of the user's snippets, for the ones you cannot
 * remember the abbreviation for.
 *
 * Built from the clipboard panel's parts — the same style attribute, the same measured size, the
 * same [ClipboardLayoutParams] and the same shared bottom row — so a theme, a keyboard height, a
 * one-handed layout and the sheet animation all apply without this class knowing about any of
 * them. It decides nothing itself: [SnippetPanel] says which rows to show, and (from the next
 * task) what a tap inserts.
 */
@SuppressLint("CustomViewStyleable")
class SnippetsPanelView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet?,
    defStyle: Int = R.attr.clipboardHistoryViewStyle,
) : LinearLayout(context, attrs, defStyle) {

    private val panelLayoutParams = ClipboardLayoutParams(context)
    private val keyBackgroundId: Int

    private lateinit var list: RecyclerView
    private lateinit var placeholderView: TextView
    private lateinit var headerView: TextView
    private var adapter: SnippetsAdapter? = null
    private var latinIME: LatinIME? = null
    private var actionListener: KeyboardActionListener? = null

    init {
        val keyboardViewAttr = context.obtainStyledAttributes(
            attrs, R.styleable.KeyboardView, defStyle, R.style.KeyboardView)
        keyBackgroundId = keyboardViewAttr.getResourceId(R.styleable.KeyboardView_keyBackground, 0)
        keyboardViewAttr.recycle()
        fitsSystemWindows = true
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        val sv = Settings.getValues()
        val width = ResourceUtils.getKeyboardWidth(context, sv) + paddingLeft + paddingRight
        val height = ResourceUtils.getSecondaryKeyboardHeight(context.resources, sv) + paddingTop + paddingBottom
        setMeasuredDimension(width, height)
    }

    /** Fills the panel and shows it. Called every time the panel is opened, so the list is always
     *  what the store holds now. */
    fun start(
        latinIME: LatinIME,
        keyVisualAttr: KeyVisualAttributes?,
        editorInfo: EditorInfo,
        keyboardActionListener: KeyboardActionListener,
    ) {
        this.latinIME = latinIME
        this.actionListener = keyboardActionListener
        val params = KeyDrawParams()
        params.updateParams(panelLayoutParams.bottomRowKeyboardHeight, keyVisualAttr)
        KeyboardTypeface.customTypeface()?.let { params.mTypeface = it }

        initialize(params)
        setupBottomRowKeyboard(editorInfo, keyboardActionListener)

        // What the user has already typed narrows the list, and is what a tap replaces.
        val query = latinIME.snippetQuery()
        val snippets = SnippetStore.getAll(context)
        val rows = SnippetPanel.rows(snippets, query) { resolvePlaceholders(it, context) }
        adapter?.rows = rows
        headerView.apply {
            text = context.getString(R.string.snippets_panel_filter, query)
            visibility = if (query.isEmpty()) GONE else VISIBLE
        }
        placeholderView.apply {
            // "nothing matches" and "nothing saved" are different problems with different answers
            text = if (snippets.isEmpty()) context.getString(R.string.snippets_panel_empty)
            else context.getString(R.string.snippets_panel_no_match, query)
            visibility = if (rows.isEmpty()) VISIBLE else INVISIBLE
        }
    }

    fun stop() {
        list.adapter = null
        latinIME = null
        actionListener = null
    }

    /** A tap on a row: insert it, then get out of the way — there is nothing else to do in the
     *  panel afterwards. */
    private fun insert(snippet: Snippet) {
        latinIME?.insertSnippet(snippet)
        actionListener?.onCodeInput(
            KeyCode.ALPHA, Constants.NOT_A_COORDINATE, Constants.NOT_A_COORDINATE, false)
    }

    private fun initialize(params: KeyDrawParams) {
        if (adapter != null) return
        headerView = findViewById(R.id.snippets_header)
        placeholderView = findViewById(R.id.snippets_empty_view)
        listOf(headerView, placeholderView).forEach {
            KeyboardTypeface.applyToTextView(it)
            it.setTextColor(params.mTextColor)
            it.setTextSize(TypedValue.COMPLEX_UNIT_PX, params.mLabelSize.toFloat())
        }
        adapter = SnippetsAdapter(panelLayoutParams, ::insert).apply {
            itemBackgroundId = keyBackgroundId
            itemTypeFace = params.mTypeface
            itemTextColor = params.mTextColor
            itemTextSize = params.mLabelSize.toFloat()
        }
        list = findViewById<RecyclerView>(R.id.snippets_list).apply {
            layoutManager = LinearLayoutManager(context)
            @Suppress("deprecation") // as in ClipboardHistoryView
            persistentDrawingCache = PERSISTENT_NO_CACHE
            panelLayoutParams.setListProperties(this)
            layoutParams.width = ResourceUtils.getKeyboardWidth(context, Settings.getValues())
        }
        list.adapter = adapter
    }

    private fun setupBottomRowKeyboard(editorInfo: EditorInfo, listener: KeyboardActionListener) {
        val keyboardView = findViewById<MainKeyboardView>(R.id.bottom_row_keyboard)
        keyboardView.setKeyboardActionListener(listener)
        PointerTracker.switchTo(keyboardView)
        // The shared bottom row: space, enter, backspace and ALPHA, which is how you leave the
        // panel. Nothing about it is clipboard-specific.
        val kls = KeyboardLayoutSet.Builder.buildEmojiClipBottomRow(context, editorInfo)
        keyboardView.setKeyboard(kls.getKeyboard(KeyboardElement.CLIPBOARD_BOTTOM_ROW))
    }

    fun setHardwareAcceleratedDrawingEnabled(enabled: Boolean) {
        if (!enabled) return
        setLayerType(LAYER_TYPE_HARDWARE, null)
    }
}
