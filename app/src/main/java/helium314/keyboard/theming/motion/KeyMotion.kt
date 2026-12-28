// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.theming.motion

import helium314.keyboard.keyboard.Key

/**
 * Told which key needs repainting.
 *
 * A `fun interface` rather than a Kotlin `(Key) -> Unit`, because the only production callers are
 * the Java classes `KeyboardView` and `PopupKeysKeyboardView`, where a Kotlin function type has to
 * return `Unit.INSTANCE` by hand at what is meant to be a one-line hook.
 */
fun interface KeyInvalidator {
    fun invalidate(key: Key)
}

/**
 * The motion state of a canvas-drawn keyboard's keys: how far each one is scaled, and how far it
 * is offset vertically.
 *
 * The keyboard is painted on a single canvas with no view per key, so a key that moves has to move
 * inside `KeyboardView.onDrawKey`. This holds the numbers that draw reads, and springs drive them.
 *
 * One instance per `KeyboardView`, never a static map: [Key] has value equality on position and
 * code, so the main keyboard and an open accent panel — visible at the same time — would collide
 * in a shared map.
 */
class KeyMotion(
    private val driver: SpringDriver = MotionSprings.realDriver,
    private val onFrame: KeyInvalidator,
) {
    private class Entry {
        var scale = 1f
        var offsetY = 0f
        var isPress = false
        var handle: Cancellable? = null
    }

    /** Insertion-ordered, so the oldest press is the one eviction takes. */
    private val entries = LinkedHashMap<Key, Entry>()

    /**
     * The active theme's motion. Set it from `setKeyboard`, once per keyboard build.
     *
     * Assigning one that is disabled stops everything in flight: the theme can be switched to
     * `"none"` from the settings screen while a key is mid-press, and a key left shrunk would stay
     * shrunk, since nothing would ever repaint it.
     */
    var motion: Motion = Motion(MotionProfile.EXPRESSIVE, 1f, true)
        set(value) {
            field = value
            if (!value.enabled) clear()
        }

    /** How many keys are moving or held down. */
    val runningCount: Int get() = entries.size

    /** The scale to draw [key] at: 1 when it has nothing in flight. */
    fun scaleOf(key: Key): Float = entries[key]?.scale ?: 1f

    /** How far down to draw [key] from its laid-out position: 0 when it has nothing in flight. */
    fun offsetYOf(key: Key): Float = entries[key]?.offsetY ?: 0f

    /** The key went down under a finger: shrink it, fast and without a wobble. */
    fun press(key: Key) {
        if (!motion.enabled) return
        evictOldestPressIfFull()
        val entry = entries.getOrPut(key) { Entry() }
        if (entry.offsetY != 0f) {
            // taking over a key that is still rising. Repaint it while it still reads as offset,
            // so the wide branch of the invalidator cleans up the band it painted below itself,
            // and only then put it back in its place.
            onFrame.invalidate(key)
            entry.offsetY = 0f
        }
        entry.isPress = true
        start(
            key, entry, entry.scale, MotionSpec.KEY_PRESS_SCALE, SpringRole.PRESS_DOWN,
            MotionSprings.SCALE_UNIT, held = true,
        ) { entry.scale = it }
    }

    /**
     * The finger came off: spring back, overshooting slightly.
     *
     * A key that was not pressed is ignored rather than animated from nowhere — the squish is
     * skipped during gesture typing, so a release can arrive for a key that was never pressed, and
     * a key that is merely *rising* must be left to finish rising rather than have its spring
     * cancelled and replaced by one that goes from 1 to 1.
     */
    fun release(key: Key) {
        val entry = entries[key]?.takeIf { it.isPress } ?: return
        start(
            key, entry, entry.scale, 1f, SpringRole.SPATIAL_FAST, MotionSprings.SCALE_UNIT,
        ) { entry.scale = it }
    }

    /**
     * Rises a whole keyboard into place, one stagger step per group.
     *
     * Each group's keys share a delay, so the caller decides what a step is: a row for a layout
     * switch, a single key for the accent panel. Rises are exempt from [MAX_CONCURRENT] — that cap
     * is there to bound concurrent presses while a finger drags across keys, and a one-shot
     * entrance for forty keys is not that.
     */
    fun rise(groups: List<List<Key>>, fromOffsetY: Float = RISE_OFFSET_Y) {
        if (!motion.enabled) return
        groups.forEachIndexed { index, group ->
            val delay = motion.staggerMs(index)
            group.forEach { key ->
                val entry = entries.getOrPut(key) { Entry() }
                entry.offsetY = fromOffsetY
                start(
                    key, entry, fromOffsetY, 0f, SpringRole.SPATIAL_DEFAULT,
                    MotionSprings.PIXEL_UNIT, delay,
                ) { entry.offsetY = it }
            }
        }
    }

    /** Stops everything and puts every key back where it belongs. */
    fun clear() {
        if (entries.isEmpty()) return
        val keys = entries.keys.toList()
        entries.values.forEach { it.handle?.cancel() }
        entries.clear()
        keys.forEach { onFrame.invalidate(it) }
    }

    private fun start(
        key: Key,
        entry: Entry,
        from: Float,
        to: Float,
        role: SpringRole,
        minVisibleChange: Float,
        delayMs: Long = 0L,
        /** Whether the key stays where the spring left it. A press settles in about a tenth of a
         *  second while the finger may rest there for much longer, and the release that ends it has
         *  to find the key still down. */
        held: Boolean = false,
        apply: (Float) -> Unit,
    ) {
        // a re-press mid-release continues from where the key actually is, which is the whole
        // reason the spring is handed the current value rather than a resting one
        entry.handle?.cancel()
        entry.handle = driver.start(
            from = from,
            to = to,
            spec = motion.spec(role),
            delayMs = delayMs,
            minVisibleChange = minVisibleChange,
            onValue = {
                apply(it)
                onFrame.invalidate(key)
            },
            onEnd = {
                if (held) apply(to) else entries.remove(key)
                onFrame.invalidate(key)
            },
        )
    }

    /**
     * Keeps concurrent presses bounded.
     *
     * Dragging a finger across keys fires a release and a press per key crossed, so without this a
     * swipe leaves a trail of springs running at once. The evicted key is put back to rest here
     * rather than by a callback: a cancelled spring deliberately does not call back.
     */
    private fun evictOldestPressIfFull() {
        if (entries.count { it.value.isPress } < MAX_CONCURRENT) return
        val oldest = entries.entries.firstOrNull { it.value.isPress } ?: return
        oldest.value.handle?.cancel()
        entries.remove(oldest.key)
        onFrame.invalidate(oldest.key)
    }

    companion object {
        /** How many keys may have a press spring running at once. */
        const val MAX_CONCURRENT = 4

        /** How far below its place a key starts when a keyboard rises in, from the prototype's
         *  `flipA`/`flipB` keyframes. */
        const val RISE_OFFSET_Y = 12f

        /** Groups keys into rows, top row first. [Key.getY] is the row's top edge. */
        fun rowsOf(keys: Collection<Key>): List<List<Key>> =
            keys.groupBy { it.y }.toSortedMap().values.toList()
    }
}
