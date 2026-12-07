// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.swipe.harness

import helium314.keyboard.swipe.KeyMap
import helium314.keyboard.swipe.KeyRect
import helium314.keyboard.swipe.SwipePoint
import kotlinx.serialization.Serializable

/**
 * A recorded swipe, as the keyboard's gesture-data gathering writes it.
 *
 * **These are deliberately our own copies**, not the classes in
 * `helium314.keyboard.latin.utils.GestureDataGathering`. That file says it "will be removed once
 * the project is finished", and the harness is the thing that has to survive the merge which
 * removes it. Only the fields the harness reads are declared; the parser ignores the rest, so the
 * recorded format gaining a field does not break anything here.
 */
@Serializable
data class RecordedGesture(
    val targetWord: String?,
    val gesture: List<RecordedPoint>,
    val keyboardInfo: RecordedKeyboard,
    val activeMode: Boolean = false,
    val suggestions: List<RecordedSuggestion> = emptyList(),
)

@Serializable
data class RecordedPoint(val id: Int, val x: Int, val y: Int, val millis: Int)

/**
 * What the engine that recorded this gesture offered for it.
 *
 * Read only as **vocabulary**, never as a label: these are the other decoder's answers, and
 * measuring against them would measure agreement with it. As distractors in a replay index they
 * are the hardest set available — real words another decoder found plausible for these very paths.
 * The score comes along because the format has it; nothing here uses it.
 */
@Serializable
data class RecordedSuggestion(val word: String, val score: Long = 0)

@Serializable
data class RecordedKeyboard(val width: Int, val height: Int, val keys: List<RecordedKey>)

@Serializable
data class RecordedKey(
    val left: Int,
    val width: Int,
    val top: Int,
    val height: Int,
    val value: String,
    val alts: List<String> = emptyList(),
)

/**
 * One [KeyMap] per distinct recorded layout.
 *
 * A live keyboard builds its key map when the layout changes — a rotation, a split, a height change
 * — and keeps it for every stroke after. Building one per recorded gesture misrepresents that, and
 * it defeats anything the decoder caches per layout: the ideal-path lengths were being recomputed
 * for every gesture, and the cache measured as a slowdown rather than the speed-up it is on a
 * device. Recorded geometry is a data class all the way down, so equal layouts really are equal.
 */
class KeyMaps {
    private val byLayout = HashMap<RecordedKeyboard, KeyMap>()

    val size: Int get() = byLayout.size

    fun of(record: RecordedGesture): KeyMap =
        byLayout.getOrPut(record.keyboardInfo) { record.keyMap() }
}

/** The layout this gesture was made on, as the decoder sees a layout. A recorded key's label and
 *  its popups are the same thing a live key's are. */
fun RecordedGesture.keyMap(): KeyMap = KeyMap(
    keyboardInfo.keys.map { key ->
        KeyRect(key.left, key.top, key.width, key.height) to (listOf(key.value) + key.alts)
    }
)

/**
 * The finger's path.
 *
 * Only the pointer that started the gesture. The gesture-data project's README warns that "some
 * gestures use 2+ pointers acting as input simultaneously", and the recording interleaves their
 * points in one list: mapping all of them turns two fingers into a zigzag across the keyboard,
 * which is neither gesture and would be scored as if it were one. The live keyboard has the same
 * rule — one `PointerTracker` owns the gesture — so this is the replay matching the device rather
 * than the harness being lenient.
 */
fun RecordedGesture.points(): List<SwipePoint> {
    val pointer = gesture.firstOrNull()?.id ?: return emptyList()
    return gesture.filter { it.id == pointer }
        .map { SwipePoint(it.x.toFloat(), it.y.toFloat(), it.millis) }
}
