// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.clipboard

import helium314.keyboard.latin.ClipboardHistoryEntry
import java.text.Normalizer
import java.util.Locale

/** Narrows [clips] to those that match what is typed. Folds each text once, not on every letter. */
class ClipFilter(private val clips: List<ClipboardHistoryEntry>) {

    private val folded by lazy { clips.map { if (it.filename == null) fold(it.text.orEmpty()) else "" } }

    /** The clips holding every word of [query], in their own order. A blank query keeps them all. */
    fun search(query: String): List<ClipboardHistoryEntry> {
        val words = fold(query).split(whitespace).filter { it.isNotEmpty() }
        if (words.isEmpty()) return clips
        return clips.filterIndexed { i, _ -> words.all { it in folded[i] } }
    }

    private companion object {
        val whitespace = Regex("\\s+")
        val marks = Regex("\\p{Mn}+")

        fun fold(text: String) =
            Normalizer.normalize(text, Normalizer.Form.NFD).replace(marks, "").lowercase(Locale.ROOT)
    }
}
