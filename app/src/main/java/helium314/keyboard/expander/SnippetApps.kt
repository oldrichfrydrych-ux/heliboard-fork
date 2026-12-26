// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.expander

import android.content.Context
import helium314.keyboard.latin.LatinIME

/**
 * Which snippets the app being typed in gets to see (T7).
 *
 * Asked by everything that offers or expands a snippet: both typing paths, the chip and the panel.
 * **Not** by `{snippet:…}`, which is why those callers keep the whole list beside the usable one: a
 * limited snippet used inside another is a building block, and the outer one decides where it goes.
 */
object SnippetApps {
    /**
     * [snippets] without the ones limited to other apps than [app].
     *
     * An [app] that is not known gets none of the limited ones: the limit is there to keep a text
     * out of places, so not knowing the place is no reason to offer it.
     */
    fun usable(snippets: List<Snippet>, app: String?): List<Snippet> =
        // Most stores limit nothing, and this runs while typing, so that case hands the list back.
        if (snippets.all { it.apps.isEmpty() }) snippets
        else snippets.filter { it.apps.isEmpty() || app in it.apps }

    /**
     * [usable] for the app [context] is typing into.
     *
     * The live editor and not `SettingsValues.mInputAttributes`: that one is rebuilt only when the
     * kind of field changes, so after a switch between two apps' plain text fields it can still
     * name the first of them.
     */
    fun here(context: Context, snippets: List<Snippet>): List<Snippet> =
        usable(snippets, (context as? LatinIME)?.currentInputEditorInfo?.packageName)
}
