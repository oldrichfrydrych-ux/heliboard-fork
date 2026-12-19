// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.expander.io

import helium314.keyboard.expander.Snippet
import helium314.keyboard.expander.TriggerMode
import kotlin.test.Test
import kotlin.test.assertEquals

class EspansoImportTest {
    private fun read(yaml: String) = EspansoImport.read(yaml.trimIndent())

    @Test fun `a basic pair becomes a snippet on delimiter`() =
        assertEquals(
            listOf(Snippet(":sig", "Olda", TriggerMode.ON_DELIMITER)),
            read("""
                matches:
                  - trigger: ":sig"
                    replace: "Olda"
            """).snippets)

    @Test fun `a double-quoted replace understands escapes`() =
        assertEquals("S pozdravem,\nOlda",
            read("""
                matches:
                  - trigger: ":sig"
                    replace: "S pozdravem,\nOlda"
            """).snippets.single().expansion)

    @Test fun `a single-quoted replace keeps backslashes and doubles quotes`() =
        assertEquals("""it's a \n""",
            read("""
                matches:
                  - trigger: ":x"
                    replace: 'it''s a \n'
            """).snippets.single().expansion)

    @Test fun `a bare scalar is read and a comment is not part of it`() =
        assertEquals("ahoj",
            read("""
                matches:
                  - trigger: :x
                    replace: ahoj   # pozdrav
            """).snippets.single().expansion)

    @Test fun `an entry with a list of triggers is skipped`() =
        assertEquals(
            listOf(EspansoSkip(":a", EspansoSkipReason.MULTIPLE_TRIGGERS)),
            read("""
                matches:
                  - triggers: [":a", ":b"]
                    replace: "x"
            """).skipped)

    @Test fun `an entry with variables is skipped as not plain text`() =
        assertEquals(
            listOf(EspansoSkip(":date", EspansoSkipReason.NOT_PLAIN_TEXT)),
            read("""
                matches:
                  - trigger: ":date"
                    replace: "{{d}}"
                    vars:
                      - name: d
                        type: date
            """).skipped)

    @Test fun `a block scalar is skipped as not plain text`() =
        assertEquals(
            listOf(EspansoSkip(":long", EspansoSkipReason.NOT_PLAIN_TEXT)),
            read("""
                matches:
                  - trigger: ":long"
                    replace: |
                      first
                      second
            """).skipped)

    /**
     * espanso's variables mean nothing here, so the person is told at import rather than left to
     * find braces in their own text weeks later.
     */
    @Test fun `a replace with braces is imported and counted`() {
        val result = read("""
            matches:
              - trigger: ":x"
                replace: "ahoj {{name}}"
        """)
        assertEquals("ahoj {{name}}", result.snippets.single().expansion)
        assertEquals(1, result.withVariables)
    }

    @Test fun `CRLF line endings read the same as LF`() =
        assertEquals(
            listOf(Snippet(":sig", "Olda", TriggerMode.ON_DELIMITER)),
            EspansoImport.read("matches:\r\n  - trigger: \":sig\"\r\n    replace: \"Olda\"\r\n").snippets)

    @Test fun `a file with no matches section reads as nothing`() {
        val result = EspansoImport.read("version: 2\nlabel: moje\n")
        assertEquals(emptyList(), result.snippets)
        assertEquals(emptyList(), result.skipped)
    }

    @Test fun `an entry with no replace is unrecognised`() =
        assertEquals(
            listOf(EspansoSkip(":x", EspansoSkipReason.UNRECOGNISED)),
            read("""
                matches:
                  - trigger: ":x"
            """).skipped)

    @Test fun `several entries are read in order and blank lines are ignored`() =
        assertEquals(listOf(":a", ":b"),
            read("""
                matches:
                  - trigger: ":a"
                    replace: "1"

                  - trigger: ":b"
                    replace: "2"
            """).snippets.map { it.trigger })

    @Test fun `an entry that is not under matches is ignored`() =
        assertEquals(emptyList(),
            read("""
                global_vars:
                  - trigger: ":x"
                    replace: "y"
            """).snippets)

    // --- fixes from the whole-branch review -----------------------------------------------

    /** The flush style: the sequence sits at the same column as `matches:`. Valid YAML, and the
     *  style espanso's own documentation uses, so reading nothing from it is not an option. */
    @Test fun `a flush sequence at the same indent as matches is read`() =
        assertEquals(
            listOf(Snippet(":a", "b", TriggerMode.ON_DELIMITER)),
            read("""
                matches:
                - trigger: ":a"
                  replace: "b"
            """).snippets)

    /** A comment used as a group separator sits at column 0 in hand-kept espanso files. Ending the
     *  section there dropped every entry after it without a word, which is the one thing an import
     *  must never do. */
    @Test fun `a comment at column zero does not end the section`() =
        assertEquals(listOf(":a", ":c"),
            read("""
                matches:
                  - trigger: ":a"
                    replace: "1"
                # druhá skupina
                  - trigger: ":c"
                    replace: "2"
            """).snippets.map { it.trigger })

    @Test fun `an entry opened by a bare dash is read`() =
        assertEquals(listOf(":a"),
            read("""
                matches:
                  -
                    trigger: ":a"
                    replace: "b"
            """).snippets.map { it.trigger })

    @Test fun `a file with no matches section says so`() {
        assertEquals(false, EspansoImport.read("version: 2\nlabel: moje\n").hasMatches)
        assertEquals(true, read("""
            matches:
              - trigger: ":a"
                replace: "b"
        """).hasMatches)
    }

    /** A quoted value running onto the next line is YAML this reader does not handle. Keeping the
     *  first line of it would import a snippet whose text is quietly half missing. */
    @Test fun `an unterminated quote is reported rather than truncated`() {
        val result = read("""
            matches:
              - trigger: ":a"
                replace: "první
                  druhý"
        """)
        assertEquals(emptyList(), result.snippets)
        assertEquals(listOf(EspansoSkip(":a", EspansoSkipReason.UNRECOGNISED)), result.skipped)
    }
}
