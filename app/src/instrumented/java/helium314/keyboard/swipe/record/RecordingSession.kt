// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.swipe.record

import helium314.keyboard.swipe.KeyRect
import helium314.keyboard.swipe.SwipePoint
import kotlinx.serialization.SerializationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** A sentence to swipe, and which group its words are measured in. */
data class PromptSentence(val category: String, val text: String) {
    val words: List<String> = text.split(' ').filter { it.isNotEmpty() }

    companion object {
        val CATEGORIES = setOf("cs", "en", "mixed")

        /** `category|sentence` per line. Blank lines and `#` comments are ignored. */
        fun parse(text: String): List<PromptSentence> {
            val sentences = text.lines().map { it.trim() }
                .filter { it.isNotEmpty() && !it.startsWith("#") }
                .map { line ->
                    val category = line.substringBefore('|')
                    require('|' in line && category in CATEGORIES) { "not a prompt: $line" }
                    PromptSentence(category, line.substringAfter('|').trim())
                }
            // A recording is found again by its sentence and position, so two alike would be one.
            require(sentences.distinctBy { it.text }.size == sentences.size) { "a sentence appears twice" }
            return sentences
        }
    }
}

/** One word of a sentence. */
data class PromptWord(val sentence: PromptSentence, val position: Int) {
    val word: String get() = sentence.words[position]
}

/** Which word is asked for next. [recorded] and [repeatLast] are the only ways it moves. */
class RecordingSession(sentences: List<PromptSentence>, alreadyDone: Set<Pair<String, Int>>) {
    private val asked = sentences.flatMap { sentence ->
        sentence.words.indices.filter { sentence.words[it].length > 1 }.map { PromptWord(sentence, it) }
    }
    private val doneWords = asked.filterTo(HashSet()) { (it.sentence.text to it.position) in alreadyDone }
    private var last: PromptWord? = null

    val total: Int get() = asked.size
    val done: Int get() = doneWords.size
    val current: PromptWord? get() = asked.firstOrNull { it !in doneWords }

    /** The word just swiped, or null when there was none left to swipe. */
    fun recorded(): PromptWord? = current?.also {
        doneWords.add(it)
        last = it
    }

    fun repeatLast() {
        last?.let(doneWords::remove)
        last = null
    }
}

/**
 * One swipe, as a line of JSON.
 *
 * The fields the measuring harness reads (`RecordedGesture`) carry its names, so it opens these the
 * way it opens the older recordings. A word swiped twice has two lines and the later one counts.
 */
@Serializable
data class SwipeRecord(
    val targetWord: String,
    val category: String,
    val sentence: String,
    val position: Int,
    val gesture: List<Point>,
    val keyboardInfo: Layout,
    val activeMode: Boolean,
) {
    @Serializable data class Point(val id: Int, val x: Int, val y: Int, val millis: Int)
    @Serializable data class Layout(val width: Int, val height: Int, val keys: List<Key>)
    @Serializable data class Key(
        val left: Int, val width: Int, val top: Int, val height: Int,
        val value: String, val alts: List<String>,
    )

    fun toLine(): String = JSON.encodeToString(serializer(), this)

    companion object {
        private val JSON = Json { ignoreUnknownKeys = true }

        fun of(
            prompt: PromptWord,
            points: List<SwipePoint>,
            keys: List<Pair<KeyRect, List<String>>>,
            width: Int,
            height: Int,
        ) = SwipeRecord(
            prompt.word, prompt.sentence.category, prompt.sentence.text, prompt.position,
            points.map { Point(0, it.x.toInt(), it.y.toInt(), it.millis) },
            Layout(width, height, keys.filter { it.second.isNotEmpty() }.map { (rect, labels) ->
                Key(rect.left, rect.width, rect.top, rect.height, labels.first(), labels.drop(1))
            }),
            activeMode = true,
        )

        /** What these lines have already recorded. A line cut short by a killed app is not a word. */
        fun wordsIn(lines: List<String>): Set<Pair<String, Int>> = lines.mapNotNullTo(HashSet()) { line ->
            try {
                JSON.decodeFromString(serializer(), line).let { it.sentence to it.position }
            } catch (e: SerializationException) {
                null
            }
        }
    }
}
