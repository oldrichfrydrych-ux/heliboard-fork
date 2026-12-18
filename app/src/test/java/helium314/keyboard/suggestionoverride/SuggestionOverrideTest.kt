// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.suggestionoverride

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Which apps may have the suggestion strip forced on them.
 *
 * These are plain JVM tests: the decision takes a list of package names and a package name, with no
 * `SharedPreferences` and no Android framework call, for the same reason
 * [helium314.keyboard.autocaps.AutoCapsOverride] takes plain ints.
 */
class SuggestionOverrideTest {
    private val idos = "cz.mafra.jizdnirady"

    @Test fun `a listed package is forced`() {
        assertTrue(SuggestionOverride.isForced(listOf(idos), idos))
    }

    @Test fun `an unlisted package is not forced`() {
        assertFalse(SuggestionOverride.isForced(listOf(idos), "org.mozilla.firefox"))
    }

    @Test fun `an empty list forces nothing`() {
        assertFalse(SuggestionOverride.isForced(emptyList(), idos))
    }

    // Review Focus 1: a suffixed sibling package must not inherit the entry.
    @Test fun `a package that merely starts with a listed one is not forced`() {
        assertFalse(SuggestionOverride.isForced(listOf(idos), "$idos.pro"))
    }

    @Test fun `a listed package that merely starts with the asked one is not forced`() {
        assertFalse(SuggestionOverride.isForced(listOf("$idos.pro"), idos))
    }

    // No EditorInfo at all. Must not match, not even against an empty list.
    @Test fun `a null package is never forced`() {
        assertFalse(SuggestionOverride.isForced(listOf(idos), null))
        assertFalse(SuggestionOverride.isForced(emptyList(), null))
    }

    // Review Focus 2: ",," from an earlier write must not become a matchable entry.
    @Test fun `blank entries match no package`() {
        assertFalse(SuggestionOverride.isForced(listOf("", " "), ""))
        assertFalse(SuggestionOverride.isForced(listOf("", " "), " "))
    }

    @Test fun `the last app holds what it is given`() {
        SuggestionOverride.rememberApp(idos, "cz.olda.keyboard")
        assertEquals(idos, SuggestionOverride.lastApp)
    }

    @Test fun `remembering null does not erase the last app`() {
        SuggestionOverride.rememberApp(idos, "cz.olda.keyboard")
        SuggestionOverride.rememberApp(null, "cz.olda.keyboard")
        assertEquals(idos, SuggestionOverride.lastApp)
    }

    // The settings screen types into its own search box; offering the keyboard itself is noise.
    @Test fun `the keyboard's own package is not remembered`() {
        SuggestionOverride.rememberApp(idos, "cz.olda.keyboard")
        SuggestionOverride.rememberApp("cz.olda.keyboard", "cz.olda.keyboard")
        assertEquals(idos, SuggestionOverride.lastApp)
    }
}
