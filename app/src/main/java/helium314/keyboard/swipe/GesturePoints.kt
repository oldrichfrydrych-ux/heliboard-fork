// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.swipe

/**
 * The finger's path, out of the flat arrays the keyboard tracks a gesture in.
 *
 * **Only the pointer that started the gesture.** The arrays interleave every pointer that was down,
 * and mapping all of them turns two fingers into a zigzag across the keyboard, which is neither
 * gesture and would be scored as if it were one. This is not hypothetical: the recorded gesture set
 * used to build this decoder contains such gestures, and the replay harness had the same bug until
 * its own single-pointer filter was added.
 */
internal object GesturePoints {

    fun pointsFrom(
        xs: IntArray,
        ys: IntArray,
        times: IntArray,
        pointerIds: IntArray,
        size: Int,
    ): List<SwipePoint> {
        val count = minOf(size, xs.size, ys.size, times.size, pointerIds.size)
        if (count <= 0) return emptyList()
        val pointer = pointerIds[0]
        val out = ArrayList<SwipePoint>(count)
        for (i in 0 until count) {
            if (pointerIds[i] == pointer) out.add(SwipePoint(xs[i].toFloat(), ys[i].toFloat(), times[i]))
        }
        return out
    }
}
