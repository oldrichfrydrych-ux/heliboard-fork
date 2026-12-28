// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.expander.panel

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Typeface
import android.util.AttributeSet
import android.util.TypedValue
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import helium314.keyboard.appprofile.AppProfile
import helium314.keyboard.event.HapticEvent
import helium314.keyboard.expander.Snippet
import helium314.keyboard.expander.SnippetApps
import helium314.keyboard.expander.SnippetStore
import helium314.keyboard.expander.SnippetUsage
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
import helium314.keyboard.latin.utils.Log
import helium314.keyboard.latin.R
import helium314.keyboard.latin.common.Constants
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.ResourceUtils
import helium314.keyboard.latin.utils.prefs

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

    // Rebuilt on every open: it is derived from the keyboard's height and width, and those change
    // without this view being recreated (keyboard height, one-handed, split, a floating resize).
    private var panelLayoutParams = ClipboardLayoutParams(context)
    private val keyBackgroundId: Int

    private var list: RecyclerView? = null
    private var placeholderView: TextView? = null
    private var headerView: TextView? = null

    /** The folder being shown, or empty for all of them. */
    private var folder: String = ""
    /** The folder last tapped in an app without a folder of its own, kept across openings. A visit to
     *  an app that has one must not change it. */
    private var keptFolder: String = ""
    /** Whether this app opens the panel on a folder of its own, see [AppProfile.folder]. */
    private var appHasFolder = false
    private var foldersScroll: View? = null
    private var foldersRow: LinearLayout? = null
    // What the keyboard's own labels look like, for the chips: set per open, like the rest.
    private var chipTextColor = 0
    private var chipTextSize = 0f
    private var chipTypeface: Typeface? = null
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

    /**
     * The panel is exactly as big as the keyboard it covers.
     *
     * The children are measured against that height rather than their own wishes, because this
     * layout has three of them where the clipboard panel has two: its list height is computed for
     * list-plus-bottom-row, so with a header as well the total overflows and the last child — the
     * bottom row, holding the key that gets you out of here — is clipped off the bottom.
     */
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val sv = Settings.getValues()
        val width = ResourceUtils.getKeyboardWidth(context, sv) + paddingLeft + paddingRight
        val height = ResourceUtils.getSecondaryKeyboardHeight(context.resources, sv) + paddingTop + paddingBottom
        super.onMeasure(
            MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY),
        )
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
        val appFolder = AppProfile.folder(context.prefs(), latinIME.currentInputEditorInfo?.packageName)
        appHasFolder = appFolder != null
        folder = appFolder ?: keptFolder
        findViews()

        // Everything below is rebuilt per open rather than once per view, because the keyboard's
        // geometry, colours and typeface all change without this view being recreated. The
        // clipboard panel does the same for the same reason.
        panelLayoutParams = ClipboardLayoutParams(context)
        val params = KeyDrawParams()
        params.updateParams(panelLayoutParams.bottomRowKeyboardHeight, keyVisualAttr)
        KeyboardTypeface.customTypeface()?.let { params.mTypeface = it }

        chipTextColor = params.mTextColor
        chipTextSize = params.mLabelSize.toFloat()
        chipTypeface = params.mTypeface
        listOf(headerView, placeholderView).forEach {
            it ?: return@forEach
            KeyboardTypeface.applyToTextView(it)
            it.setTextColor(params.mTextColor)
            it.setTextSize(TypedValue.COMPLEX_UNIT_PX, params.mLabelSize.toFloat())
        }
        adapter = SnippetsAdapter(panelLayoutParams, ::insert, ::feedbackOnPress).apply {
            itemBackgroundId = keyBackgroundId
            itemTypeFace = params.mTypeface
            itemTextColor = params.mTextColor
            itemTextSize = params.mLabelSize.toFloat()
        }
        list?.apply {
            layoutManager = LinearLayoutManager(context)
            @Suppress("deprecation") // as in ClipboardHistoryView
            persistentDrawingCache = PERSISTENT_NO_CACHE
            // Deliberately not ClipboardLayoutParams.setListProperties: its list height is
            // computed for a panel with two children, and this one has a header too. The layout's
            // own weight gets it right whether the header is showing or not.
            layoutParams.width = ResourceUtils.getKeyboardWidth(context, Settings.getValues())
            // Attached here, not in findViews: stop() detaches it, and the panel is reopened far
            // more often than it is created.
            adapter = this@SnippetsPanelView.adapter
        }
        setupBottomRowKeyboard(editorInfo, keyboardActionListener)
        fill()
    }

    /**
     * Re-reads the query and the list.
     *
     * The panel's own bottom row has space, enter and backspace, so the text in front of the
     * cursor changes while the panel is open — and then the list, the header and what a tap
     * would replace no longer describe it.
     */
    fun refresh() {
        if (latinIME != null) fill()
    }

    private fun fill() {
        val latinIME = latinIME ?: return
        // What the user has already typed narrows the list, and is what a tap replaces.
        val query = latinIME.snippetQuery()
        // Every snippet, for resolving a nested {snippet:...} reference: a snippet in another folder
        // still has to resolve, or filtering the list would quietly break the previews.
        val all = SnippetStore.getAll(context)
        // What this app gets to see. A folder holding nothing for it gets no chip either.
        val usable = SnippetApps.here(latinIME, all)
        fillFolders(usable)
        val snippets = SnippetPanel.ordered(SnippetPanel.inFolder(usable, folder), SnippetUsage.read(context))
        // The snippet list so a nested `{snippet:…}` previews resolved rather than as itself. No
        // selection: a preview is drawn before the tap that would consume one.
        //
        // Resolving cannot be allowed to take the keyboard down from here. This runs for *every*
        // stored snippet, on the main thread, and again on every keystroke the panel's own bottom
        // row sends — so one snippet with a pathological nesting or an illegal `{date:…}` pattern
        // would otherwise crash the panel on open. `SnippetChipView.create` is wrapped for the
        // same reason; this was the one resolving path that was not.
        val rows = try {
            SnippetPanel.rows(snippets, query) {
                resolvePlaceholders(it, context, snippets = all)
            }
        } catch (e: Throwable) {
            Log.e(TAG, "resolving a snippet preview failed; showing the list unresolved", e)
            SnippetPanel.rows(snippets, query) { it }
        }
        adapter?.rows = rows
        headerView?.apply {
            text = context.getString(R.string.snippets_panel_filter, query)
            visibility = if (query.isEmpty()) GONE else VISIBLE
        }
        placeholderView?.apply {
            // "nothing matches" and "nothing saved" are different problems with different answers
            text = if (all.isEmpty()) context.getString(R.string.snippets_panel_empty)
            else if (usable.isEmpty()) context.getString(R.string.snippets_panel_none_here)
            else context.getString(R.string.snippets_panel_no_match, query)
            visibility = if (rows.isEmpty()) VISIBLE else INVISIBLE
        }
    }

    fun stop() {
        list?.adapter = null
        adapter = null
        latinIME = null
        actionListener = null
    }

    /** A tap on a row: insert it, then get out of the way — there is nothing else to do in the
     *  panel afterwards. */
    private fun insert(snippet: Snippet) {
        actionListener?.onReleaseKey(KeyCode.NOT_SPECIFIED, false)
        latinIME?.insertSnippet(snippet)
        actionListener?.onCodeInput(
            KeyCode.ALPHA, Constants.NOT_A_COORDINATE, Constants.NOT_A_COORDINATE, false)
    }

    /** Rows are keys, and every other key in this keyboard gives feedback. The row layout turns
     *  the system's own off, as the clipboard rows do, so the keyboard's settings decide. */
    private fun feedbackOnPress() {
        actionListener?.onPressKey(KeyCode.NOT_SPECIFIED, 0, 1, HapticEvent.KEY_PRESS)
    }

    /**
     * The chip row: "all" plus one chip per folder that exists.
     *
     * Rebuilt rather than diffed, because the list is a handful of folders and the panel is already
     * redrawing every row around it. A folder that stops existing takes its chip with it, and if the
     * chosen one is among them the list falls back to all of them rather than showing nothing.
     */
    private fun fillFolders(snippets: List<Snippet>) {
        val row = foldersRow ?: return
        val folders = SnippetPanel.folders(snippets)
        if (folder.isNotEmpty() && folder !in folders) choose("")
        foldersScroll?.visibility = if (folders.isEmpty()) GONE else VISIBLE
        row.removeAllViews()
        if (folders.isEmpty()) return
        for (name in listOf("") + folders) {
            row.addView(folderChip(name))
        }
    }

    private fun choose(name: String) {
        folder = name
        if (!appHasFolder) keptFolder = name
    }

    private fun folderChip(name: String): View = FolderChip.create(
        context,
        label = if (name.isEmpty()) context.getString(R.string.snippets_panel_folder_all) else name,
        selected = name == folder,
        textColor = chipTextColor,
        textSizePx = chipTextSize,
        typeface = chipTypeface,
    ) {
        choose(name)
        fill()
    }

    private fun findViews() {
        if (list != null) return
        headerView = findViewById(R.id.snippets_header)
        foldersScroll = findViewById(R.id.snippets_folders_scroll)
        foldersRow = findViewById(R.id.snippets_folders)
        placeholderView = findViewById(R.id.snippets_empty_view)
        list = findViewById(R.id.snippets_list)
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

    private companion object {
        private const val TAG = "SnippetsPanelView"
    }
}
