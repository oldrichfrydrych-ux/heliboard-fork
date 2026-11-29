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
)

@Serializable
data class RecordedPoint(val id: Int, val x: Int, val y: Int, val millis: Int)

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

/** The layout this gesture was made on, as the decoder sees a layout. A recorded key's label and
 *  its popups are the same thing a live key's are. */
fun RecordedGesture.keyMap(): KeyMap = KeyMap(
    keyboardInfo.keys.map { key ->
        KeyRect(key.left, key.top, key.width, key.height) to (listOf(key.value) + key.alts)
    }
)

/** The finger's path. Only one pointer matters for a gesture. */
fun RecordedGesture.points(): List<SwipePoint> =
    gesture.map { SwipePoint(it.x.toFloat(), it.y.toFloat(), it.millis) }
