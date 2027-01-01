// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.expander

/** When an entry of the clipboard history offers to become a snippet (F8). */
object ClipToSnippet {

    /**
     * Whether the entry described by [text] and [filename] offers to become a snippet.
     *
     * [expanderEnabled] and [storeWritable] are read once per opening of the clipboard panel rather
     * than per entry, so they arrive as values rather than as a `Context`.
     *
     * An entry with a [filename] is an image — the label it may carry is a description of a
     * picture, not text the user meant to keep — and an entry that is blank would make a snippet of
     * nothing. [storeWritable] is false when the stored snippets did not parse, in which case
     * `SnippetStore` refuses every write to keep the user's only copy intact, and the dialog's Save
     * would close on nothing saved. None of the three offers, so there is never an icon here whose
     * tap does nothing.
     */
    @JvmStatic
    fun offers(
        text: String?,
        filename: String?,
        expanderEnabled: Boolean,
        storeWritable: Boolean,
    ): Boolean = expanderEnabled && storeWritable && filename == null && !text.isNullOrBlank()
}
