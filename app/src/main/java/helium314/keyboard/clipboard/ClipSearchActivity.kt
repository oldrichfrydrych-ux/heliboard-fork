// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.clipboard

import android.annotation.SuppressLint
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.ContextThemeWrapper
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.core.content.withStyledAttributes
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isInvisible
import androidx.core.view.updatePadding
import androidx.core.view.inputmethod.EditorInfoCompat
import androidx.core.widget.doAfterTextChanged
import androidx.recyclerview.widget.StaggeredGridLayoutManager
import helium314.keyboard.keyboard.KeyboardSwitcher
import helium314.keyboard.keyboard.KeyboardTheme
import helium314.keyboard.keyboard.KeyboardTypeface
import helium314.keyboard.keyboard.clipboard.ClipboardAdapter
import helium314.keyboard.keyboard.clipboard.ClipboardHistoryRecyclerView
import helium314.keyboard.keyboard.clipboard.ClipboardLayoutParams
import helium314.keyboard.keyboard.clipboard.OnKeyEventListener
import helium314.keyboard.latin.ClipboardHistoryManager
import helium314.keyboard.latin.LatinIME
import helium314.keyboard.latin.R
import helium314.keyboard.latin.common.ColorType
import helium314.keyboard.latin.settings.Settings
import java.lang.ref.WeakReference

/**
 * Searches the clipboard history in a window between the app and the keyboard.
 *
 * A window of its own, like the emoji search, because a keyboard's view cannot hold the input focus:
 * this way the query is an ordinary field, and swiping and suggestions work in it. The rows are the
 * clipboard panel's own.
 */
class ClipSearchActivity : ComponentActivity(), OnKeyEventListener {

    private lateinit var manager: ClipboardHistoryManager
    private lateinit var clipAdapter: ClipboardAdapter
    private lateinit var query: EditText
    private lateinit var empty: TextView
    private lateinit var filter: ClipFilter
    private var undoBar: UndoBar? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val ime = ime?.get()
        if (ime == null) { // the keyboard is gone, and with it the field to paste into
            finish()
            return
        }
        manager = ime.clipboardHistoryManager
        enableEdgeToEdge()
        setContentView(R.layout.clip_search)
        val root = findViewById<View>(R.id.clip_search_root)
        root.setOnClickListener { finish() }
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val taken = insets.getInsets(WindowInsetsCompat.Type.systemBars()
                or WindowInsetsCompat.Type.displayCutout() or WindowInsetsCompat.Type.ime())
            view.updatePadding(taken.left, taken.top, taken.right, taken.bottom)
            WindowInsetsCompat.CONSUMED
        }
        setUpList()
        setUpField()
        reload()
        KeyboardSwitcher.getInstance().resetKeyboardStateToAlphabet() // also closes the panel, and its offer to put clips back
        undoBar = UndoBar(findViewById<View>(R.id.clip_search_list).parent as FrameLayout) { reload() }.apply { start() }
        query.requestFocus()
    }

    override fun onDestroy() {
        undoBar?.stop()
        super.onDestroy()
    }

    @SuppressLint("CustomViewStyleable")
    private fun setUpList() {
        val colors = Settings.getValues().mColors
        colors.setBackground(findViewById(R.id.clip_search_panel), ColorType.MAIN_BACKGROUND)
        empty = findViewById(R.id.clip_search_empty)
        empty.setTextColor(colors.get(ColorType.KEY_TEXT))
        KeyboardTypeface.applyToTextView(empty)

        val themed = ContextThemeWrapper(this, KeyboardTheme.getKeyboardTheme(this).mStyleId)
        clipAdapter = ClipboardAdapter(ClipboardLayoutParams(this), this).apply {
            themed.withStyledAttributes(null, R.styleable.KeyboardView, R.attr.keyboardViewStyle, R.style.KeyboardView) {
                itemBackgroundId = getResourceId(R.styleable.KeyboardView_keyBackground, 0)
            }
            themed.withStyledAttributes(null, R.styleable.ClipboardHistoryView, R.attr.clipboardHistoryViewStyle, R.style.ClipboardHistoryView) {
                pinnedIconResId = getResourceId(R.styleable.ClipboardHistoryView_iconPinnedClip, 0)
            }
            itemTypeFace = KeyboardTypeface.customTypeface()
            itemTextColor = colors.get(ColorType.KEY_TEXT)
            itemTextSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 16f, resources.displayMetrics)
            clipboardHistoryManager = manager
            onHistoryChanged = ::reload
        }
        findViewById<ClipboardHistoryRecyclerView>(R.id.clip_search_list).apply {
            layoutManager = StaggeredGridLayoutManager(
                resources.getInteger(R.integer.config_clipboard_keyboard_col_count), StaggeredGridLayoutManager.VERTICAL)
            adapter = clipAdapter
        }
    }

    private fun setUpField() {
        val colors = Settings.getValues().mColors
        query = findViewById<EditText>(R.id.clip_search_query).apply {
            setBackgroundColor(colors.get(ColorType.EMOJI_SEARCH_BACKGROUND))
            setTextColor(colors.get(ColorType.EMOJI_SEARCH_TEXT))
            setHintTextColor(colors.get(ColorType.EMOJI_SEARCH_TEXT) and 0x00FFFFFF or 0x80000000.toInt())
            KeyboardTypeface.applyToTextView(this)
            privateImeOptions = PickedClip.SEARCH_FIELD
            // What is searched for is as private as the clips themselves: nothing learns it.
            imeOptions = EditorInfo.IME_ACTION_DONE or EditorInfoCompat.IME_FLAG_NO_PERSONALIZED_LEARNING or
                EditorInfo.IME_FLAG_NO_EXTRACT_UI
            isSaveEnabled = false
            doAfterTextChanged { show(it.toString()) }
        }
        fun button(id: Int, onClick: () -> Unit) = findViewById<ImageButton>(id).apply {
            colors.setColor(this, ColorType.KEY_ICON)
            setOnClickListener { onClick() }
        }
        button(R.id.clip_search_back) { finish() }
        button(R.id.clip_search_clear) { query.text.clear() }
    }

    private fun reload() {
        filter = ClipFilter(manager.getHistoryEntries())
        show(query.text.toString())
    }

    @SuppressLint("NotifyDataSetChanged") // the whole list is another one after each letter
    private fun show(text: String) {
        val found = filter.search(text)
        clipAdapter.shownEntries = found
        clipAdapter.notifyDataSetChanged()
        empty.isInvisible = found.isNotEmpty()
    }

    override fun onKeyDown(clipId: Long) = Unit

    override fun onKeyUp(clipId: Long) {
        PickedClip.pick(clipId)
        finish()
    }

    override fun onSnippetFromClip(clipId: Long) = Unit // the action is not offered here
    override fun onPartPicked(part: String) = Unit // neither are the parts

    companion object {
        private var ime: WeakReference<LatinIME>? = null

        @JvmStatic fun open(latinIME: LatinIME) {
            ime = WeakReference(latinIME)
            PickedClip.searchOpened(latinIME.currentInputEditorInfo)
            latinIME.startActivity(Intent(latinIME, ClipSearchActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK))
        }

        /** Called once a field has started: pastes what was chosen, if this is where it belongs. */
        @JvmStatic fun onFieldStarted(latinIME: LatinIME, field: EditorInfo) {
            val id = PickedClip.takeFor(field) ?: return
            // After the start has finished, so that the text goes through an input that is set up.
            Handler(Looper.getMainLooper()).post {
                if (latinIME.currentInputEditorInfo !== field) return@post
                val clip = latinIME.clipboardHistoryManager.getHistoryEntryContent(id) ?: return@post
                val listener = latinIME.mKeyboardActionListener
                if (clip.filename != null) listener.onContent(clip.getContentInfo(latinIME))
                else listener.onTextInput(clip.text)
            }
        }
    }
}
