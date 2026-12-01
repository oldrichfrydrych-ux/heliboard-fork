// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.expander

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The placeholder pattern, which had never been tested and never once worked on a phone.
 *
 * Android's regular expressions are ICU-backed and reject a literal `}` that is not escaped;
 * the JVM's engine accepts it. Unit tests run on the JVM — Robolectric does not shadow
 * `java.util.regex` — so a pattern that is fine here can throw `PatternSyntaxException` on the
 * device. It did: from the static initialiser of this file, which made the whole class
 * unusable, and because a class-initialisation failure is an `Error` rather than an
 * `Exception`, it took the keyboard down with it instead of being swallowed.
 *
 * The first test is the only shape of regression test that can catch this class of bug from
 * here. It is checking the pattern's text, not its behaviour, deliberately.
 */
@RunWith(RobolectricTestRunner::class)
class PlaceholdersTest {
    private val context get() = ApplicationProvider.getApplicationContext<Context>()

    @Test fun thePatternEscapesEveryLiteralBrace() {
        val withoutEscapedBraces = PLACEHOLDER_REGEX.pattern
            .replace("\\{", "").replace("\\}", "")
        assertTrue(
            !withoutEscapedBraces.contains('{') && !withoutEscapedBraces.contains('}'),
            "a literal brace is unescaped, which Android's regex engine rejects at compile time: " +
                PLACEHOLDER_REGEX.pattern
        )
    }

    @Test fun theCursorPlaceholderBecomesTheMarker() {
        assertEquals(CURSOR_MARKER, resolvePlaceholders("{cursor}", context))
    }

    @Test fun aDatePlaceholderTakesItsOwnPattern() {
        val year = SimpleDateFormat("yyyy", Locale.getDefault()).format(Date())
        assertEquals("in $year.", resolvePlaceholders("in {date:yyyy}.", context))
    }

    @Test fun aDatePlaceholderWithNoPatternUsesTheDefault() {
        val expected = SimpleDateFormat("d. M. yyyy", Locale.getDefault()).format(Date())
        assertEquals(expected, resolvePlaceholders("{date}", context))
    }

    @Test fun aTimePlaceholderWithNoPatternUsesTheDefault() {
        val expected = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
        assertEquals(expected, resolvePlaceholders("{time}", context))
    }

    /** Anything the first version does not implement — `{input:Label}`, `{choice:a|b}` — has to
     *  survive untouched rather than disappear from the expansion. */
    @Test fun anUnknownPlaceholderIsLeftAlone() {
        assertEquals("a {input:Name} b", resolvePlaceholders("a {input:Name} b", context))
    }

    @Test fun textWithNoPlaceholderIsUnchanged() {
        assertEquals("Děkuji", resolvePlaceholders("Děkuji", context))
    }

    // ------- date offsets -------

    @Test fun aDatePlaceholderTakesAPositiveDayOffset() {
        val expected = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())
            .format(Date(System.currentTimeMillis() + 7L * 24 * 60 * 60 * 1000))
        assertEquals(expected, resolvePlaceholders("{date+7d:yyyy-MM-dd}", context))
    }

    @Test fun aDatePlaceholderTakesANegativeOffsetAndOtherUnits() {
        val cal = Calendar.getInstance()
        cal.add(Calendar.WEEK_OF_YEAR, -1)
        val expected = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(cal.time)
        assertEquals(expected, resolvePlaceholders("{date-1w:yyyy-MM-dd}", context))
    }

    @Test fun anOffsetWithNoFormatUsesTheDefault() {
        val cal = Calendar.getInstance()
        cal.add(Calendar.YEAR, 1)
        val expected = SimpleDateFormat("d. M. yyyy", Locale.getDefault()).format(cal.time)
        assertEquals(expected, resolvePlaceholders("{date+1y}", context))
    }

    /** Review Focus: a malformed offset is a visible literal, not a crash and not a silent gap. */
    @Test fun aMalformedOffsetIsLeftAlone() {
        assertEquals("{date+}", resolvePlaceholders("{date+}", context))
        assertEquals("{date+xd}", resolvePlaceholders("{date+xd}", context))
        assertEquals(
            "{date+99999999999999d}",
            resolvePlaceholders("{date+99999999999999d}", context),
        )
    }

    // ------- the selection -------

    @Test fun theSelectionPlaceholderInsertsTheSelectedText() {
        assertEquals("„ahoj“", resolvePlaceholders("„{selection}“", context, selection = "ahoj"))
    }

    /** Review Focus: written for wrapping, typed with nothing selected. */
    @Test fun theSelectionPlaceholderIsEmptyWithNoSelection() {
        assertEquals("„“", resolvePlaceholders("„{selection}“", context))
    }

    // ------- nested snippets -------

    @Test fun aNestedSnippetIsResolvedInPlace() {
        val sig = Snippet(";sig", "Jan Novák", TriggerMode.ON_DELIMITER)
        assertEquals(
            "Bye, Jan Novák",
            resolvePlaceholders("Bye, {snippet:;sig}", context, snippets = listOf(sig)),
        )
    }

    @Test fun aNestedSnippetMatchesItsTriggerIgnoringCase() {
        val sig = Snippet(";sig", "Jan Novák", TriggerMode.ON_DELIMITER)
        assertEquals(
            "Jan Novák",
            resolvePlaceholders("{snippet:;SIG}", context, snippets = listOf(sig)),
        )
    }

    @Test fun aNestedSnippetResolvesItsOwnPlaceholders() {
        val inner = Snippet(";y", "{date:yyyy}", TriggerMode.ON_DELIMITER)
        val year = SimpleDateFormat("yyyy", Locale.getDefault()).format(Date())
        assertEquals(year, resolvePlaceholders("{snippet:;y}", context, snippets = listOf(inner)))
    }

    /** Review Focus: an unknown abbreviation is a typo the user should be able to see. */
    @Test fun anUnknownNestedSnippetIsLeftAlone() {
        assertEquals(
            "{snippet:;nope}",
            resolvePlaceholders("{snippet:;nope}", context, snippets = emptyList()),
        )
    }

    /** Review Focus: this runs on the typing path, so a cycle has to terminate. */
    @Test fun aCycleOfNestedSnippetsTerminates() {
        val a = Snippet(";a", "x{snippet:;b}", TriggerMode.ON_DELIMITER)
        val b = Snippet(";b", "y{snippet:;a}", TriggerMode.ON_DELIMITER)
        val resolved = resolvePlaceholders("{snippet:;a}", context, snippets = listOf(a, b))
        assertTrue(resolved.length < 50, "a cycle should stop, got ${resolved.length} characters")
        assertFalse(resolved.contains("{snippet:"))
    }
}
