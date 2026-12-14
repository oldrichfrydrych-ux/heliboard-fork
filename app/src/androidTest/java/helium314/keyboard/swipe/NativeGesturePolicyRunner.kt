// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.swipe

import android.content.Context
import com.android.inputmethod.keyboard.ProximityInfo
import com.android.inputmethod.latin.BinaryDictionary
import helium314.keyboard.keyboard.Key
import helium314.keyboard.keyboard.internal.TouchPositionCorrection
import helium314.keyboard.latin.NgramContext
import helium314.keyboard.latin.R
import helium314.keyboard.latin.common.ComposedData
import helium314.keyboard.latin.common.InputPointers
import helium314.keyboard.latin.dictionary.Dictionary
import helium314.keyboard.latin.settings.SettingsValuesForSuggestion
import helium314.keyboard.swipe.harness.RecordedGesture
import helium314.keyboard.swipe.harness.RecordedKeyboard
import java.io.File
import java.util.Locale

/**
 * Drives the native gesture policy the way the keyboard drives it, from a recorded gesture.
 *
 * The policy is never called from Kotlin in the running app: `SwipeTyping` steps aside and the
 * normal `BinaryDictionary.getSuggestions` path reaches it with `mIsBatchMode` set. So this is
 * that same call, and nothing here is a second implementation of the decode -- what it builds is
 * only the two things the call needs and a recording does not carry: a `BinaryDictionary` over a
 * real `.dict`, and a `ProximityInfo` over the recorded keyboard.
 *
 * **The geometry comes from the recording, not from the phone.** Feeding it the live layout would
 * measure the policy against a keyboard the gesture was never drawn on, and would make the
 * comparison with the Kotlin engine -- which reads the recorded geometry -- a comparison of two
 * different questions. The grid resolution and the touch-position correction still come from the
 * app's own resources, because those are properties of this build rather than of the recording.
 *
 * Test-only, and in the androidTest source set deliberately: nothing in the app needs it.
 */
class NativeGesturePolicyRunner(context: Context, dictionaries: List<File>) : AutoCloseable {

    private val dictionaries: List<BinaryDictionary> = dictionaries.map { file ->
        BinaryDictionary(
            file.absolutePath,
            /* offset = */ 0L,
            file.length(),
            /* useFullEditDistance = */ false,
            localeOf(file),
            Dictionary.TYPE_MAIN,
            /* isUpdatable = */ false,
        )
    }

    private val gridWidth = context.resources.getInteger(R.integer.config_keyboard_grid_width)
    private val gridHeight = context.resources.getInteger(R.integer.config_keyboard_grid_height)

    /** One per distinct layout, as the real keyboard has one per `Keyboard`, not one per decode. */
    private val proximity = HashMap<RecordedKeyboard, ProximityInfo>()

    /** The suggestion settings a swipe is decoded under; neither flag is about the spatial model. */
    private val settings = SettingsValuesForSuggestion(false, false)

    /**
     * Nanoseconds the most recent [decode] spent inside each dictionary's own beam, in the order the
     * dictionaries were given. A swipe on this phone pays the sum of these, but the figure that says
     * whether the decoder itself is fast is the slowest single beam -- the sum hides which one is
     * slow, and a change to the beam shows up in one entry rather than smeared across the total.
     */
    val lastDecodeNanos: List<Long> get() = perDictionaryNanos

    private val perDictionaryNanos = ArrayList<Long>()

    fun decode(record: RecordedGesture, max: Int = 3): List<String> {
        // Cleared before the early return, not inside the loop below: a record with no points is
        // still a record the caller decoded, and leaving the previous one's timings in place would
        // have it report figures for a gesture that was never run.
        perDictionaryNanos.clear()
        val points = record.gesture
        if (points.isEmpty()) return emptyList()
        val pointers = InputPointers(points.size)
        for (point in points) {
            pointers.addPointer(point.x, point.y, point.id, point.millis)
        }
        val composed = ComposedData(pointers, /* mIsBatchMode = */ true, /* mTypedWord = */ "")
        val handle = proximityFor(record.keyboardInfo).nativeProximityInfo

        // Every installed dictionary answers, and the merge is by the score the native side
        // returned -- the same thing DictionaryFacilitator does when two locales are live.
        val answers = ArrayList<Pair<String, Int>>()
        for (dictionary in dictionaries) {
            val weight = floatArrayOf(Dictionary.NOT_A_WEIGHT_OF_LANG_MODEL_VS_SPATIAL_MODEL)
            // Timed around this call and nothing else, and recorded before the null check, so the
            // entries stay aligned with the dictionary order even when one of them answers nothing.
            val started = System.nanoTime()
            val suggestions = dictionary.getSuggestions(
                composed,
                NgramContext.EMPTY_PREV_WORDS_INFO,
                handle,
                settings,
                /* sessionId = */ 0,
                /* weightForLocale = */ 1.0f,
                weight,
            )
            perDictionaryNanos.add(System.nanoTime() - started)
            if (suggestions == null) continue
            suggestions.forEach { answers.add(it.word to it.score) }
        }
        return answers.sortedByDescending { it.second }.map { it.first }.distinct().take(max)
    }

    private fun proximityFor(layout: RecordedKeyboard): ProximityInfo = proximity.getOrPut(layout) {
        // Only keys whose label is a single code point become proximity keys; ProximityInfo drops
        // everything below the space character anyway, which is every function key.
        val keys = layout.keys.mapNotNull { key ->
            val label = key.value
            if (label.isEmpty() || label.codePointCount(0, label.length) != 1) return@mapNotNull null
            Key(
                label, /* iconName = */ null, label.codePointAt(0),
                /* outputText = */ null, /* hintLabel = */ null,
                /* labelFlags = */ 0, Key.BACKGROUND_TYPE_NORMAL,
                key.left, key.top, key.width, key.height,
                /* horizontalGap = */ 0, /* verticalGap = */ 0,
            )
        }.sortedWith(compareBy({ it.y }, { it.x }))
        ProximityInfo(
            gridWidth, gridHeight, layout.width, layout.height,
            mostCommon(keys.map { it.width }), mostCommon(keys.map { it.height }),
            keys, TouchPositionCorrection(),
        )
    }

    /** What `Keyboard` calls the most common key width: the mode, not the mean. */
    private fun mostCommon(values: List<Int>): Int =
        values.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key ?: 1

    /**
     * The cache directory is named for the locale it holds, which is how the app finds these
     * files in the first place. A directory name that is not a tag yields the root locale, which
     * only affects case handling, never the spatial model.
     */
    private fun localeOf(dictionary: File): Locale =
        Locale.forLanguageTag(dictionary.parentFile?.name.orEmpty())

    /**
     * Whether any live dictionary holds this word, counted the way the A/B counts a hit.
     *
     * The A/B compares a suggestion to the target with `ignoreCase`, so a target the trie holds
     * only in another case form is still reachable and has to count as covered. `isInDictionary`
     * is an exact lookup, so the folding happens here, in the dictionary's own locale.
     *
     * Diacritics are deliberately NOT folded. The A/B demands them in the answer, so a word the
     * trie holds only undecorated is not a word the A/B would ever score as a hit.
     */
    fun holdsWord(word: String): Boolean = dictionaries.any { dictionary ->
        caseFormsOf(word, dictionary.mLocale).any(dictionary::isInDictionary)
    }

    /** Whether a dictionary holds this word exactly as the recording spells it. */
    fun holdsWordExactly(word: String): Boolean = dictionaries.any { it.isInDictionary(word) }

    /** The spellings a case-insensitive comparison would accept. */
    private fun caseFormsOf(word: String, locale: Locale?): List<String> {
        val l = locale ?: Locale.ROOT
        val lower = word.lowercase(l)
        return listOf(word, lower, lower.replaceFirstChar { it.titlecase(l) }).distinct()
    }

    override fun close() {
        dictionaries.forEach { it.close() }
        // ProximityInfo frees its native side in finalize() and exposes no release; the test
        // process ends long before a handful of layouts matters.
        proximity.clear()
    }
}
