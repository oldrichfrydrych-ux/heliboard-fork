// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.toolbar

import helium314.keyboard.panel.Spoken
import androidx.core.view.ViewCompat
import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import android.text.TextUtils
import android.util.AttributeSet
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.edit
import androidx.core.content.withStyledAttributes
import helium314.keyboard.event.HapticEvent
import helium314.keyboard.keyboard.KeyboardActionListener
import helium314.keyboard.keyboard.KeyboardSwitcher
import helium314.keyboard.keyboard.internal.keyboard_parser.floris.KeyCode
import helium314.keyboard.latin.AudioAndHapticFeedbackManager
import helium314.keyboard.latin.R
import helium314.keyboard.latin.RichInputMethodManager
import helium314.keyboard.latin.common.ColorType
import helium314.keyboard.latin.common.Constants
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.ResourceUtils
import helium314.keyboard.latin.utils.ToolbarKey
import helium314.keyboard.latin.utils.createToolbarKey
import helium314.keyboard.latin.utils.defaultToolbarPref
import helium314.keyboard.latin.utils.dpToPx
import helium314.keyboard.latin.utils.getCodeForToolbarKey
import helium314.keyboard.latin.utils.prefs
import helium314.keyboard.panel.PanelHeader
import helium314.keyboard.settings.SettingsRequest
import helium314.keyboard.keyboard.KeyboardTypeface

/**
 * The keys that have no place on the toolbar, each with its name.
 *
 * As large as the keyboard it covers, and a mode of the keyboard like the snippets panel, so the
 * insets, the one-handed layout and the way back are the ones every panel has.
 */
class MorePanelView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet?,
    defStyle: Int = R.attr.clipboardHistoryViewStyle,
) : LinearLayout(context, attrs, defStyle) {

    private var listener: KeyboardActionListener? = null
    private var keyBackgroundId = 0

    /** The strip above the panel while it is open. */
    var header: PanelHeader? = null
        private set

    init {
        @SuppressLint("CustomViewStyleable") // the background of a key is what it takes from the keyboard
        context.withStyledAttributes(attrs, R.styleable.KeyboardView, defStyle, R.style.KeyboardView) {
            keyBackgroundId = getResourceId(R.styleable.KeyboardView_keyBackground, 0)
        }
        fitsSystemWindows = true
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val values = Settings.getValues()
        val width = ResourceUtils.getKeyboardWidth(context, values) + paddingLeft + paddingRight
        val height = ResourceUtils.getSecondaryKeyboardHeight(resources, values) + paddingTop + paddingBottom
        super.onMeasure(
            MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY),
        )
    }

    fun start(listener: KeyboardActionListener) {
        this.listener = listener
        ViewCompat.setAccessibilityPaneTitle(this, context.getString(R.string.tactus_more))
        header?.remove()
        header = PanelHeader(context) { close() }.apply {
            setContent(PanelHeader.title(context, context.getString(R.string.tactus_more)))
            addView(PanelHeader.textButton(context, context.getString(R.string.tactus_more_edit)) {
                SettingsRequest.offer(SettingsRequest.Toolbar)
                send(KeyCode.SETTINGS)
            })
            showOver(this@MorePanelView)
        }
        findViewById<TextView>(R.id.more_panel_note).apply {
            KeyboardTypeface.applyToTextView(this)
            setTextColor(Settings.getValues().mColors.get(ColorType.KEY_HINT_TEXT))
        }
        fill()
    }

    fun stop() {
        header?.remove()
        header = null
        listener = null
        findViewById<LinearLayout>(R.id.more_panel_keys)?.removeAllViews()
    }

    private fun fill() {
        val grid = findViewById<LinearLayout>(R.id.more_panel_keys)
        grid.removeAllViews()
        val keys = ToolbarPlaces.behindMore(pref(context.prefs())).filter { it != ToolbarKey.VOICE || hasVoiceInput() }
        for (row in keys.chunked(COLUMNS)) {
            val line = LinearLayout(context)
            for (key in row) line.addView(cell(key), cellSize())
            repeat(COLUMNS - row.size) { line.addView(View(context), cellSize()) }
            grid.addView(line, LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        }
    }

    private fun cellSize() = LayoutParams(0, 72.dpToPx(resources), 1f).apply {
        val gap = 4.dpToPx(resources)
        setMargins(gap, gap, gap, gap)
    }

    private fun cell(key: ToolbarKey): View = LinearLayout(context).apply {
        val colors = Settings.getValues().mColors
        orientation = VERTICAL
        gravity = Gravity.CENTER
        tag = key
        setBackgroundResource(keyBackgroundId)
        colors.setBackground(this, ColorType.KEY_BACKGROUND)
        val icon: ImageButton = createToolbarKey(context, key)
        val activated = icon.isActivated
        addView(ImageView(context).apply {
            setImageDrawable(icon.drawable)
            isActivated = activated
            colors.setColor(this, ColorType.TOOL_BAR_KEY)
        }, LayoutParams(24.dpToPx(resources), 24.dpToPx(resources)))
        addView(TextView(context).apply {
            KeyboardTypeface.applyToTextView(this)
            text = context.getString(shortName(key))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTextColor(colors.get(ColorType.KEY_TEXT))
            gravity = Gravity.CENTER
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            setPadding(2.dpToPx(resources), 5.dpToPx(resources), 2.dpToPx(resources), 0)
        }, LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        PanelHeader.onTap(this) { use(key) }
        setOnLongClickListener { moveToStrip(key); true }
        contentDescription = context.getString(shortName(key)) // the label may be scrolled out of view
        Spoken.asButton(this, if (key in ON_OR_OFF) ({ activated }) else null)
        Spoken.hold(this, context.getString(R.string.tactus_spoken_move))
    }

    private fun use(key: ToolbarKey) {
        val listener = listener // closing lets go of it
        if (key !in TAPPED_AGAIN) close()
        val code = getCodeForToolbarKey(key)
        if (code != KeyCode.UNSPECIFIED) send(code, listener)
    }

    private fun moveToStrip(key: ToolbarKey) {
        AudioAndHapticFeedbackManager.getInstance().performHapticFeedback(this, HapticEvent.KEY_LONG_PRESS)
        val prefs = context.prefs()
        // The strip listens to the setting and puts the key up by itself.
        prefs.edit { putString(Settings.PREF_TOOLBAR_KEYS, ToolbarPlaces.moveToStrip(pref(prefs), key)) }
        KeyboardSwitcher.getInstance().showToast(
            context.getString(R.string.tactus_more_moved, context.getString(shortName(key))), true)
        fill()
    }

    private fun pref(prefs: SharedPreferences) = prefs.getString(Settings.PREF_TOOLBAR_KEYS, defaultToolbarPref)!!

    private fun hasVoiceInput() =
        Settings.getValues().mShowsVoiceInputKey && RichInputMethodManager.getInstance().isShortcutImeReady

    private fun close() = send(KeyCode.TOOLBAR_MORE)

    /** As if it came from the strip, which is where these keys would be if there was room. */
    private fun send(code: Int, to: KeyboardActionListener? = listener) {
        to?.onCodeInput(code, Constants.SUGGESTION_STRIP_COORDINATE, Constants.SUGGESTION_STRIP_COORDINATE, false)
    }

    fun setHardwareAcceleratedDrawingEnabled(enabled: Boolean) {
        if (enabled) setLayerType(LAYER_TYPE_HARDWARE, null)
    }

    companion object {
        private const val COLUMNS = 4

        /** Keys that are tapped several times in a row, so the panel stays for them. */
        private val TAPPED_AGAIN = setOf(
            ToolbarKey.UNDO, ToolbarKey.REDO, ToolbarKey.LEFT, ToolbarKey.RIGHT, ToolbarKey.UP, ToolbarKey.DOWN,
            ToolbarKey.WORD_LEFT, ToolbarKey.WORD_RIGHT, ToolbarKey.PAGE_UP, ToolbarKey.PAGE_DOWN,
            ToolbarKey.FULL_LEFT, ToolbarKey.FULL_RIGHT, ToolbarKey.PAGE_START, ToolbarKey.PAGE_END,
        )

        /** Keys that stay on or off, which only their colour shows. */
        val ON_OR_OFF = setOf(
            ToolbarKey.INCOGNITO, ToolbarKey.AUTOCORRECT, ToolbarKey.ONE_HANDED, ToolbarKey.SPLIT, ToolbarKey.BACKGROUND_GATHERING,
        )

        /** One or two words: the names in the settings are too long to stand under an icon. */
        fun shortName(key: ToolbarKey): Int = when (key) {
            ToolbarKey.VOICE -> R.string.tactus_key_voice
            ToolbarKey.CLIPBOARD -> R.string.clipboard
            ToolbarKey.SNIPPETS -> R.string.tactus_key_snippets
            ToolbarKey.NUMPAD -> R.string.tactus_key_numpad
            ToolbarKey.DPAD -> R.string.tactus_key_dpad
            ToolbarKey.UNDO -> R.string.tactus_key_undo
            ToolbarKey.REDO -> R.string.tactus_key_redo
            ToolbarKey.SETTINGS -> R.string.settings
            ToolbarKey.SELECT_ALL -> R.string.tactus_key_select_all
            ToolbarKey.SELECT_WORD -> R.string.tactus_key_select_word
            ToolbarKey.EDIT_TEXT -> R.string.tactus_key_edit_text
            ToolbarKey.COPY -> android.R.string.copy
            ToolbarKey.CUT -> android.R.string.cut
            ToolbarKey.PASTE -> android.R.string.paste
            ToolbarKey.ONE_HANDED -> R.string.tactus_key_one_handed
            ToolbarKey.FLOATING -> R.string.tactus_key_floating
            ToolbarKey.SPLIT -> R.string.tactus_key_split
            ToolbarKey.INCOGNITO -> R.string.tactus_key_incognito
            ToolbarKey.AUTOCORRECT -> R.string.tactus_key_autocorrect
            ToolbarKey.CLEAR_CLIPBOARD -> R.string.clear_clipboard
            ToolbarKey.SEARCH_CLIPBOARD -> R.string.tactus_key_search_clipboard
            ToolbarKey.CLOSE_HISTORY -> R.string.tactus_panel_back
            ToolbarKey.EMOJI -> R.string.emoji
            ToolbarKey.LEFT -> R.string.tactus_key_left
            ToolbarKey.RIGHT -> R.string.tactus_key_right
            ToolbarKey.UP -> R.string.tactus_key_up
            ToolbarKey.DOWN -> R.string.tactus_key_down
            ToolbarKey.WORD_LEFT -> R.string.tactus_key_word_left
            ToolbarKey.WORD_RIGHT -> R.string.tactus_key_word_right
            ToolbarKey.PAGE_UP -> R.string.tactus_key_page_up
            ToolbarKey.PAGE_DOWN -> R.string.tactus_key_page_down
            ToolbarKey.FULL_LEFT -> R.string.tactus_key_line_start
            ToolbarKey.FULL_RIGHT -> R.string.tactus_key_line_end
            ToolbarKey.PAGE_START -> R.string.tactus_key_text_start
            ToolbarKey.PAGE_END -> R.string.tactus_key_text_end
            ToolbarKey.BACKGROUND_GATHERING -> R.string.tactus_key_gathering
        }
    }
}
