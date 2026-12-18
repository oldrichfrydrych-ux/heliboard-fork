// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.expander

import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A snippet's stored shape, and the promise that growing it costs nobody their snippets.
 *
 * The store keeps every snippet as one JSON string in one preference, written by a build that knew
 * nothing about names or folders. The assignment asks for a test against a **real old string** --
 * not one this code generated, which would only prove the code agrees with itself.
 */
class SnippetMetadataTest {

    private val json = Json { ignoreUnknownKeys = true }

    /**
     * Written by hand, as a build before this feature would have stored it: a trigger, an expansion,
     * and nothing else. Not even `mode`, which was itself added the same way.
     */
    private val storedBeforeThisFeature = """[{"trigger":";adr","expansion":"Nová 1, Praha"}]"""

    @Test fun aSnippetStoredBeforeThisFeatureStillReadsBack() {
        val snippets = json.decodeFromString<List<Snippet>>(storedBeforeThisFeature)

        assertEquals(1, snippets.size)
        val only = snippets.single()
        assertEquals(";adr", only.trigger)
        assertEquals("Nová 1, Praha", only.expansion)
        assertEquals(TriggerMode.ON_DELIMITER, only.mode, "an old snippet changed when it fires")
        assertEquals("", only.name, "an old snippet came back with a name it never had")
        assertEquals("", only.folder)
    }

    @Test fun aNamedFolderedSnippetSurvivesARoundTrip() {
        val snippet = Snippet(
            trigger = ";adr", expansion = "Nová 1, Praha",
            mode = TriggerMode.IMMEDIATE, name = "Adresa domů", folder = "Osobní",
        )

        val back = json.decodeFromString<List<Snippet>>(json.encodeToString(listOf(snippet)))

        assertEquals(snippet, back.single())
    }
}
