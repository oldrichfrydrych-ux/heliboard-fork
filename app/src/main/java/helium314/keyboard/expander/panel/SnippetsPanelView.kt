// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.expander.panel

import androidx.core.view.ViewCompat
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.Gravity
import android.view.View
import android.widget.HorizontalScrollView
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
import helium314.keyboard.expander.editor.SnippetPreview
import helium314.keyboard.keyboard.KeyboardActionListener
import helium314.keyboard.keyboard.KeyboardTypeface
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
import helium314.keyboard.panel.PanelHeader
import helium314.keyboard.settings.SettingsRequest

/**
 * The snippets panel: the keyboard's own list of the user's snippets, for the ones you cannot
 * remember the abbreviation for.
 *
 * As large as the keyboard it covers and in its colours. The way back, the folders and a new snippet
 * are in the strip above it, see [PanelHeader], so the whole height is left for the list. It decides
 * nothing itself: [SnippetPanel] says which rows to show and what a tap inserts.
 */
@SuppressLint("CustomViewStyleable")
class SnippetsPanelView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet?,
    defStyle: Int = R.attr.clipboardHistoryViewStyle,
) : LinearLayout(context, attrs, defStyle) {

    private var list: RecyclerView? = null
    private var placeholderView: TextView? = null
    private var filterView: TextView? = null

    /** The folder being shown, or empty for all of them. */
    private var folder: String = ""
    /** The folder last tapped in an app without a folder of its own, kept across openings. A visit to
     *  an app that has one must not change it. */
    private var keptFolder: String = ""
    /** Whether this app opens the panel on a folder of its own, see [AppProfile.folder]. */
    private var appHasFolder = false
    private var foldersRow: LinearLayout? = null
    /** Set when the user asks for all the snippets although what they typed finds some. */
    private var showsAll = false

    /** The strip above the panel while it is open. */
    var header: PanelHeader? = null
        private set

    // What the keyboard's own labels look like, for the chips: set per open, like the rest.
    private var chipTextColor = 0
    private var chipTypeface: Typeface? = null
    private var adapter: SnippetsAdapter? = null
    private var latinIME: LatinIME? = null
    private var actionListener: KeyboardActionListener? = null

    init {
        fitsSystemWindows = true
    }

    /** The panel is exactly as big as the keyboard it covers. */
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
        keyboardActionListener: KeyboardActionListener,
    ) {
        this.latinIME = latinIME
        this.actionListener = keyboardActionListener
        val appFolder = AppProfile.folder(context.prefs(), latinIME.currentInputEditorInfo?.packageName)
        appHasFolder = appFolder != null
        folder = appFolder ?: keptFolder
        showsAll = false
        findViews()
        ViewCompat.setAccessibilityPaneTitle(this, context.getString(R.string.snippets))
        showHeader()

        // Everything below is rebuilt per open rather than once per view, because the keyboard's
        // geometry, colours and typeface all change without this view being recreated. The
        // clipboard panel does the same for the same reason.
        val params = KeyDrawParams()
        params.updateParams(ClipboardLayoutParams(context).bottomRowKeyboardHeight, keyVisualAttr)
        KeyboardTypeface.customTypeface()?.let { params.mTypeface = it }

        chipTextColor = params.mTextColor
        chipTypeface = params.mTypeface
        listOf(filterView, placeholderView).forEach {
            it ?: return@forEach
            KeyboardTypeface.applyToTextView(it)
            it.setTextColor(params.mTextColor)
        }
        adapter = SnippetsAdapter(::insert, ::edit, ::feedbackOnPress).apply {
            itemTypeFace = params.mTypeface
            itemTextColor = params.mTextColor
        }
        list?.apply {
            layoutManager = LinearLayoutManager(context)
            @Suppress("deprecation") // as in ClipboardHistoryView
            persistentDrawingCache = PERSISTENT_NO_CACHE
            layoutParams.width = ResourceUtils.getKeyboardWidth(context, Settings.getValues())
            // Attached here, not in findViews: stop() detaches it, and the panel is reopened far
            // more often than it is created.
            adapter = this@SnippetsPanelView.adapter
        }
        fill()
    }

    /** Reads what is typed again: a hardware keyboard can change it while the panel is open. */
    fun refresh() {
        if (latinIME != null) fill()
    }

    private fun fill() {
        val latinIME = latinIME ?: return
        // What the user has already typed narrows the list, and is what a tap replaces.
        val typed = if (showsAll) "" else latinIME.snippetQuery()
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
        // stored snippet, on the main thread — so one snippet with a pathological nesting or an illegal `{date:…}` pattern
        // would otherwise crash the panel on open. `SnippetChipView.create` is wrapped for the
        // same reason; this was the one resolving path that was not.
        // A word that finds nothing was not a search. An empty list would be a dead end: there is no
        // key in the panel to delete the word with.
        val query = if (snippets.any { it.matches(typed) }) typed else ""
        val rows = try {
            SnippetPanel.rows(snippets, query) { SnippetPreview.text(context, it, all) }
        } catch (e: Throwable) {
            Log.e(TAG, "resolving a snippet preview failed; showing the list unresolved", e)
            SnippetPanel.rows(snippets, query) { it }
        }
        adapter?.rows = rows
        filterView?.apply {
            text = context.getString(R.string.tactus_snippets_filter, query)
            visibility = if (query.isEmpty()) GONE else VISIBLE
        }
        list?.visibility = if (rows.isEmpty()) INVISIBLE else VISIBLE // a screen reader would stop at it
        placeholderView?.apply {
            text = context.getString(if (all.isEmpty()) R.string.tactus_snippets_none else R.string.snippets_panel_none_here)
            visibility = if (rows.isEmpty()) VISIBLE else INVISIBLE
        }
    }

    fun stop() {
        header?.remove()
        header = null
        foldersRow = null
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
        send(KeyCode.ALPHA)
    }

    private fun edit(snippet: Snippet) = openSettings(SettingsRequest.EditSnippet(snippet.trigger))

    /** [KeyCode.SETTINGS] puts away what is being typed and the keyboard before it opens them. */
    private fun openSettings(request: SettingsRequest) {
        SettingsRequest.offer(request)
        send(KeyCode.SETTINGS)
    }

    private fun send(code: Int) =
        actionListener?.onCodeInput(code, Constants.NOT_A_COORDINATE, Constants.NOT_A_COORDINATE, false)

    /** The way back, a chip for every folder, and a new snippet. */
    private fun showHeader() {
        header?.remove()
        val row = LinearLayout(context).apply {
            id = R.id.snippets_folders
            gravity = Gravity.CENTER_VERTICAL
        }
        foldersRow = row
        header = PanelHeader(context) { send(KeyCode.ALPHA) }.apply {
            setContent(HorizontalScrollView(context).apply {
                isHorizontalScrollBarEnabled = false
                addView(row, LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT)
            })
            if (!SnippetStore.isUnreadable(context)) // nothing could be saved then
                addButton(R.drawable.ic_plus, context.getString(R.string.expander_add_snippet)) {
                    openSettings(SettingsRequest.NewSnippet(""))
                }
            showOver(this@SnippetsPanelView)
        }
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
        row.removeAllViews()
        if (folders.isEmpty()) {
            row.addView(PanelHeader.title(context, context.getString(R.string.snippets)))
            return
        }
        for (name in listOf("") + folders) {
            row.addView(folderChip(name), LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT)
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
        typeface = chipTypeface,
    ) {
        choose(name)
        fill()
    }

    private fun findViews() {
        if (list != null) return
        filterView = findViewById<TextView>(R.id.snippets_header).also {
            PanelHeader.onTap(it) {
                showsAll = true
                fill()
            }
        }
        placeholderView = findViewById(R.id.snippets_empty_view)
        list = findViewById(R.id.snippets_list)
    }

    fun setHardwareAcceleratedDrawingEnabled(enabled: Boolean) {
        if (!enabled) return
        setLayerType(LAYER_TYPE_HARDWARE, null)
    }

    private companion object {
        private const val TAG = "SnippetsPanelView"
    }
}
