// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.expander

import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals

/** Which snippets an app gets to see. The hooks that ask are in `SnippetAppsInputTest`. */
class SnippetAppsTest {
    private val everywhere = Snippet(";a", "Ahoj")
    private val mailOnly = Snippet(";m", "S pozdravem", apps = setOf("mail", "mail.work"))
    private val both = listOf(everywhere, mailOnly)

    @Test fun `a snippet with no apps is usable anywhere`() =
        assertEquals(listOf(everywhere), SnippetApps.usable(listOf(everywhere), "chat"))

    @Test fun `a limited snippet is usable in each of its apps`() {
        assertEquals(both, SnippetApps.usable(both, "mail"))
        assertEquals(both, SnippetApps.usable(both, "mail.work"))
    }

    @Test fun `a limited snippet is not usable in another app`() =
        assertEquals(listOf(everywhere), SnippetApps.usable(both, "chat"))

    @Test fun `a package that only starts the same is another app`() =
        assertEquals(listOf(everywhere), SnippetApps.usable(both, "mail.wo"))

    /** Not knowing the app is not permission: the limit exists to keep a text out of places. */
    @Test fun `an app that names no package gets only the unlimited ones`() =
        assertEquals(listOf(everywhere), SnippetApps.usable(both, null))

    @Test fun `a snippet stored before this feature is usable anywhere`() {
        val old = Json.decodeFromString<List<Snippet>>("""[{"trigger":";adr","expansion":"Nová 1"}]""")
        assertEquals(emptySet(), old.single().apps)
    }

    @Test fun `the apps survive a round trip`() =
        assertEquals(both, Json.decodeFromString<List<Snippet>>(Json.encodeToString(both)))
}
