// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.swipe

/** One key's rectangle, in whatever pixel space the keyboard was laid out in. */
data class KeyRect(val left: Int, val top: Int, val width: Int, val height: Int) {
    val centreX: Float get() = left + width / 2f
    val centreY: Float get() = top + height / 2f
}

/**
 * Where each character lives on a layout.
 *
 * Built from each key paired with every string it can produce — its own label first, then its
 * popups. That is one rule for two sources: the live keyboard, and the geometry stored in a
 * recorded gesture. It is also what makes diacritics work: `č` is a popup over `c`, so a swipe
 * that passes over `c` is a swipe over `č`, which is why c-e-s-k-y can decode to `česky`.
 *
 * Only the first character of each label is taken. A multi-character key label is a key you cannot
 * swipe through letter by letter anyway.
 */
class KeyMap(keys: List<Pair<KeyRect, List<String>>>) {
    private val byChar: Map<Char, KeyRect> = buildMap {
        for ((rect, labels) in keys) {
            for (label in labels) {
                val char = label.firstOrNull()?.lowercaseChar() ?: continue
                // The first key to claim a character keeps it: a label beats another key's popup.
                putIfAbsent(char, rect)
            }
        }
    }

    /**
     * Each distinct key, with every character it produces.
     *
     * The inverse of [byChar], and the shape needed to ask which keys a stroke passed near: that is
     * one distance test per *key*, and a key answers for all its popups at once. Walking the
     * char-to-key map instead would measure to the same key once per accent.
     */
    internal val keys: List<Pair<KeyRect, List<Char>>> = buildList {
        val byRect = LinkedHashMap<KeyRect, MutableList<Char>>()
        for ((char, rect) in byChar) byRect.getOrPut(rect) { ArrayList() }.add(char)
        for ((rect, chars) in byRect) add(rect to chars)
    }

    /** The centre of the key [char] is produced by, or null if this layout cannot produce it. */
    fun centreOf(char: Char): Pair<Float, Float>? =
        byChar[char.lowercaseChar()]?.let { it.centreX to it.centreY }

    /** The x of the key [char] is produced by, or `Float.NaN` if this layout cannot produce it.
     *  Primitive and unboxed, unlike [centreOf]: this is the innermost loop of every decode, and
     *  a `Pair` of boxed floats per lookup there costs hundreds of thousands of allocations. */
    fun centreXOf(char: Char): Float = byChar[char.lowercaseChar()]?.centreX ?: Float.NaN

    /** The y of the key [char] is produced by, or `Float.NaN`. */
    fun centreYOf(char: Char): Float = byChar[char.lowercaseChar()]?.centreY ?: Float.NaN

    /** The width of the key [char] is produced by, or null if this layout cannot produce it.
     *  Distances are measured in key widths so the same miss means the same thing on a phone and
     *  on a tablet. */
    fun widthOf(char: Char): Float? = byChar[char.lowercaseChar()]?.width?.toFloat()

    /** [widthOf] without the box, or `Float.NaN`. The scorer asks this once per candidate word, and
     *  a `Float?` there is one allocation per candidate — the same reason [centreXOf] exists. */
    fun widthOrNaN(char: Char): Float = byChar[char.lowercaseChar()]?.width?.toFloat() ?: Float.NaN

    /** Whether every character of [word] is somewhere on this layout. A word that fails this can
     *  never be a candidate, so the index drops it rather than the decoder. */
    fun covers(word: String): Boolean = word.all { byChar.containsKey(it.lowercaseChar()) }

    /**
     * Whether [other] puts every character on exactly the same rectangle.
     *
     * For telling a *new layout* from the *same layout in a different shift state*. The keyboard
     * keeps a separate `Keyboard` instance per element, and the lower-case, auto-shifted and
     * manually-shifted alphabets are different elements with identical geometry — so instance
     * identity alone says "new layout" several times a sentence, and everything cached per layout
     * is thrown away each time. Compared only when an identity check has already missed.
     */
    internal fun sameGeometryAs(other: KeyMap): Boolean = byChar == other.byChar
}
