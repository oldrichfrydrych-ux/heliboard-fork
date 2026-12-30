// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.textedit

import android.content.Context
import android.view.inputmethod.ExtractedTextRequest
import helium314.keyboard.keyboard.Key
import helium314.keyboard.keyboard.KeyboardSwitcher
import helium314.keyboard.keyboard.internal.KeyboardIconsSet
import helium314.keyboard.keyboard.internal.keyboard_parser.floris.KeyCode
import helium314.keyboard.latin.LatinIME
import helium314.keyboard.latin.R
import helium314.keyboard.latin.utils.InputTypeUtils

/** A long press of Enter sends the text on to Iter or Lente, in place of the clipboard and the emoji. */
object EnterSendKeys {

    /** [popupKeys] of Enter with the two keys in, for the apps that are installed. */
    fun offer(popupKeys: String, isPassword: Boolean, context: Context): String =
        withSendKeys(popupKeys, isPassword, SendTo.TASK.isInstalled(context), SendTo.EVENT.isInstalled(context))

    /** Opens the form of [app] with the selection, or else with the whole field. The field keeps its text. */
    @JvmStatic fun send(latinIME: LatinIME, app: SendTo) {
        val text = textToSend(latinIME)
        if (text.length > TextEditing.MOST_CHARS) {
            KeyboardSwitcher.getInstance().showToast(latinIME.getString(R.string.send_text_too_long), true)
            return
        }
        app.intent(latinIME, text)?.let(latinIME::startActivity)
    }

    private fun textToSend(latinIME: LatinIME): String {
        val inputType = latinIME.currentInputEditorInfo?.inputType ?: 0
        if (InputTypeUtils.isAnyPasswordInputType(inputType)) return ""
        val connection = latinIME.inputLogic.mConnection
        return (TextEditing.selection(connection) ?: wholeField(latinIME)).ifBlank { "" }
    }

    private fun wholeField(latinIME: LatinIME): String {
        val request = ExtractedTextRequest().apply { hintMaxChars = Int.MAX_VALUE }
        val extracted = latinIME.currentInputConnection?.getExtractedText(request, 0)
        // Some apps answer with nothing, or only with the part around the cursor.
        if (extracted?.text != null && extracted.startOffset == 0) return extracted.text.toString()
        val connection = latinIME.inputLogic.mConnection
        val most = TextEditing.MOST_CHARS + 1
        return connection.getTextBeforeCursor(most, 0)?.toString().orEmpty() +
            connection.getTextAfterCursor(most, 0)?.toString().orEmpty()
    }
}

/**
 * [popupKeys] with the keys for a [task] and an [event] in place of the clipboard and the emoji.
 *
 * Task always ends up above the finger, so that holding and letting go does the same everywhere. That
 * is the first key where the popup orders the keys itself, and the last one where their order is fixed.
 *
 * False is an app that is not installed. Without either app nothing changes. A password field
 * gets neither key, and loses the clipboard all the same.
 */
fun withSendKeys(popupKeys: String, isPassword: Boolean, task: Boolean, event: Boolean): String {
    val old = popupKeys.split(",")
    if (!task && !event || old.none { it in REPLACED }) return popupKeys
    val (keys, layout) = old.filterNot { it in REPLACED }.partition { '|' in it }
    val sendKeys = if (isPassword) emptyList() else listOfNotNull(
        if (task) "${KeyboardIconsSet.PREFIX_ICON}${SendTo.TASK.iconName}|!code/${KeyCode.SEND_TASK}" else null,
        if (event) "${KeyboardIconsSet.PREFIX_ICON}${SendTo.EVENT.iconName}|!code/${KeyCode.SEND_EVENT}" else null,
    )
    val isFixedOrder = layout.any { it.startsWith(Key.POPUP_KEYS_FIXED_COLUMN_ORDER) }
    val all = if (isFixedOrder) keys + sendKeys.reversed() else sendKeys + keys
    val newLayout = layout.map {
        if (it.startsWith(Key.POPUP_KEYS_FIXED_COLUMN_ORDER)) Key.POPUP_KEYS_FIXED_COLUMN_ORDER + all.size else it
    }
    return (newLayout + all).joinToString(",")
}

private val REPLACED = setOf("!icon/clipboard_action_key|!code/key_clipboard", "!icon/emoji_action_key|!code/key_emoji")
