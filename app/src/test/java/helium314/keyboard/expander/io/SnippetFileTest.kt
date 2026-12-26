// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.expander.io

import helium314.keyboard.expander.Snippet
import helium314.keyboard.expander.TriggerMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SnippetFileTest {
    private val one = Snippet(";zj", "Zjištění: ", TriggerMode.IMMEDIATE, "Zjištění", "Audit", setOf("mail"))

    private fun snippetsOf(text: String) =
        (SnippetFile.decode(text) as SnippetFileRead.Snippets).snippets

    @Test fun `a round trip keeps every field`() =
        assertEquals(listOf(one), snippetsOf(SnippetFile.encode(listOf(one))))

    @Test fun `the file names its version and is pretty-printed`() {
        val text = SnippetFile.encode(listOf(one))
        assertTrue(text.contains("\"version\": 2"))
        assertTrue(text.contains("\n  "))
    }

    @Test fun `defaults are left out of the file`() {
        val text = SnippetFile.encode(listOf(Snippet(";a", "b")))
        assertFalse(text.contains("mode"))
        assertFalse(text.contains("folder"))
        assertFalse(text.contains("apps"))
    }

    @Test fun `a bare array is read as version 1`() =
        assertEquals(
            listOf(Snippet(";a", "b")),
            snippetsOf("""[{"trigger":";a","expansion":"b"}]"""))

    @Test fun `a newer version is refused and says which`() =
        assertEquals(
            SnippetFileRead.TooNew(3),
            SnippetFile.decode("""{"version":3,"snippets":[]}"""))

    @Test fun `a version 1 file is still read`() =
        assertEquals(
            listOf(Snippet(";a", "b", TriggerMode.IMMEDIATE, "n", "f")),
            snippetsOf("""{"version":1,"snippets":[{"trigger":";a","expansion":"b","mode":"IMMEDIATE","name":"n","folder":"f"}]}"""))

    @Test fun `an unknown field in a version 1 file is ignored`() =
        assertEquals(
            listOf(Snippet(";a", "b")),
            snippetsOf("""{"version":1,"colour":"red","snippets":[{"trigger":";a","expansion":"b"}]}"""))

    /**
     * A build that added a trigger mode would raise [SnippetFile.VERSION] with it, and such a file
     * is refused with the message that says so. A file carrying a mode this build does not know
     * *without* a raised version is therefore damaged, not newer — and dropping just that record
     * would hand back a library quietly missing a snippet the user can see in the file.
     */
    @Test fun `an unknown mode refuses the whole file`() =
        assertEquals(
            SnippetFileRead.Unreadable,
            SnippetFile.decode("""{"version":1,"snippets":[{"trigger":";a","expansion":"b","mode":"ON_SHRUG"}]}"""))

    @Test fun `text that is not json is unreadable`() =
        assertEquals(SnippetFileRead.Unreadable, SnippetFile.decode("ahoj"))

    @Test fun `an empty file is unreadable`() =
        assertEquals(SnippetFileRead.Unreadable, SnippetFile.decode("   \n "))

    @Test fun `a file with no snippets reads as an empty list`() =
        assertEquals(emptyList(), snippetsOf("""{"version":1,"snippets":[]}"""))
}
