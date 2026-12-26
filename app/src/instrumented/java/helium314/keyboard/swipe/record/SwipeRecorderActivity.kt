// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.swipe.record

import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.text.InputType
import android.text.SpannableString
import android.text.style.BackgroundColorSpan
import android.text.style.ForegroundColorSpan
import android.view.Gravity
import android.view.WindowInsets
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import helium314.keyboard.keyboard.Keyboard
import helium314.keyboard.swipe.KeyboardKeyMap
import helium314.keyboard.swipe.SwipePoint
import helium314.keyboard.swipe.SwipeTyping
import java.io.File

/**
 * Shows sentences to swipe and stores the strokes, for T3's measurement.
 *
 * Only in the `instrumented` build, so none of it can reach the everyday keyboard. The sentences
 * and the recordings are files in the app's own external folder, moved by cable: neither belongs in
 * a public repository.
 *
 * The next word comes after every stroke, whatever the decoder made of it. Waiting for the right
 * word would record only the strokes it already understands.
 */
class SwipeRecorderActivity : Activity() {

    private lateinit var session: RecordingSession
    private lateinit var sentence: TextView
    private lateinit var progress: TextView
    private lateinit var field: EditText

    private val recordings by lazy { File(getExternalFilesDir(null), "swipe/sentence-recordings.jsonl") }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val padding = (20 * resources.displayMetrics.density).toInt()
        progress = TextView(this)
        sentence = TextView(this).apply { textSize = 28f; setPadding(0, padding, 0, padding) }
        val repeat = Button(this).apply {
            text = "Zopakovat poslední slovo"
            setOnClickListener { session.repeatLast(); show() }
        }
        field = EditText(this).apply {
            // What the decoder guessed is not shown: correcting it is a habit, and it is not the task.
            setTextColor(Color.TRANSPARENT)
            isCursorVisible = false
            hint = "Přejeď zvýrazněné slovo"
            inputType = InputType.TYPE_CLASS_TEXT
            // The prompts are not Olda's own words, so the keyboard must not learn them.
            imeOptions = EditorInfo.IME_ACTION_NONE or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.TOP
            for (view in listOf(progress, sentence, repeat, field)) addView(view)
            setOnApplyWindowInsetsListener { view, insets ->
                val top = if (android.os.Build.VERSION.SDK_INT >= 30)
                    insets.getInsets(WindowInsets.Type.systemBars()).top
                else @Suppress("DEPRECATION") insets.systemWindowInsetTop
                view.setPadding(padding, top + padding, padding, padding)
                insets
            }
        }
        setContentView(content)

        val prompts = File(getExternalFilesDir(null), "swipe/sentences.txt")
        if (!prompts.isFile) {
            session = RecordingSession(emptyList(), emptySet())
            sentence.text = "Chybí soubor s větami."
            return
        }
        val before = if (recordings.isFile) recordings.readLines() else emptyList()
        session = RecordingSession(PromptSentence.parse(prompts.readText()), SwipeRecord.wordsIn(before))
        show()
        field.requestFocus()
        @Suppress("DEPRECATION")
        window.setSoftInputMode(
            WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE or
                WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
        )
    }

    override fun onResume() {
        super.onResume()
        // Called on the decoding thread; the keyboard runs in this same process.
        SwipeTyping.onGestureFinished = { points, keyboard -> runOnUiThread { store(points, keyboard) } }
    }

    override fun onPause() {
        SwipeTyping.onGestureFinished = null
        super.onPause()
    }

    private fun store(points: List<SwipePoint>, keyboard: Keyboard) {
        val prompt = session.current ?: return
        if (points.size < 2) return
        val keys = keyboard.sortedKeys.map { KeyboardKeyMap.rectOf(it) to KeyboardKeyMap.labelsOf(it) }
        val line = SwipeRecord.of(prompt, points, keys, keyboard.mOccupiedWidth, keyboard.mOccupiedHeight).toLine()
        try {
            // A newline first, so a line cut short by a killed app cannot swallow this one.
            recordings.appendText("\n" + line)
        } catch (e: java.io.IOException) {
            progress.text = "Nahrávku se nepodařilo uložit: ${e.message}"
            return
        }
        session.recorded()
        show()
    }

    private fun show() {
        progress.text = "${session.done} z ${session.total}"
        val prompt = session.current
        if (prompt == null) {
            sentence.text = "Hotovo, děkuji."
            return
        }
        val words = prompt.sentence.words
        val start = words.take(prompt.position).sumOf { it.length + 1 }
        sentence.text = SpannableString(words.joinToString(" ")).apply {
            setSpan(BackgroundColorSpan(Color.rgb(255, 214, 0)), start, start + prompt.word.length, 0)
            setSpan(ForegroundColorSpan(Color.BLACK), start, start + prompt.word.length, 0)
        }
    }
}
