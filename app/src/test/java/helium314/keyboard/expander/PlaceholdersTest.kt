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
 * The two tests that read the pattern's *text* rather than its behaviour are the only shape of
 * regression test that can catch this class of bug from here, and there is one per construct the
 * engines disagree about: unescaped braces, which ICU rejects outright, and `\d`, which ICU
 * silently widens to every Unicode digit. A new construct arriving in this pattern needs its own.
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

    /**
     * Review, important: the depth limit bounds depth, not work.
     *
     * Nothing capped how many `{snippet:…}` one body may hold, so total resolutions were `kᵈ` —
     * ten references five deep is a hundred thousand regex replaces on the typing path, which is
     * the spec's "a snippet that can hang the keyboard" reached without a cycle at all.
     *
     * Each surviving `a` here costs exactly one substitution of `;z`, so the output length is the
     * work done.
     */
    @Test fun aWideFanOutOfNestedSnippetsIsBounded() {
        val z = Snippet(";z", "a", TriggerMode.ON_DELIMITER)
        val y = Snippet(";y", "{snippet:;z}".repeat(10), TriggerMode.ON_DELIMITER)
        val x = Snippet(";x", "{snippet:;y}".repeat(10), TriggerMode.ON_DELIMITER)
        val resolved = resolvePlaceholders("{snippet:;x}", context, snippets = listOf(x, y, z))
        assertTrue(
            resolved.length <= MAX_SNIPPET_SUBSTITUTIONS,
            "${resolved.length} substitutions survived a budget of $MAX_SNIPPET_SUBSTITUTIONS",
        )
    }

    /**
     * Review, minor: the depth cut ran before the lookup, so at the limit an unknown abbreviation
     * vanished — breaking the "a typo is visible rather than silently blank" rule for the one case
     * where it is hardest to notice. Only a cut *cycle* may resolve to nothing.
     */
    @Test fun anUnknownNestedSnippetSurvivesEvenAtTheDepthLimit() {
        val chain = listOf(
            Snippet(";a", "{snippet:;b}", TriggerMode.ON_DELIMITER),
            Snippet(";b", "{snippet:;c}", TriggerMode.ON_DELIMITER),
            Snippet(";c", "{snippet:;d}", TriggerMode.ON_DELIMITER),
            Snippet(";d", "{snippet:;e}", TriggerMode.ON_DELIMITER),
            Snippet(";e", "{snippet:;nope}", TriggerMode.ON_DELIMITER),
        )
        assertEquals(
            "{snippet:;nope}",
            resolvePlaceholders("{snippet:;a}", context, snippets = chain),
        )
    }

    /**
     * Review, minor: `{selection:foo}` dropped its argument, which is the very thing the offset
     * guard exists to prevent one line above it.
     */
    @Test fun aSelectionWithAnArgumentIsLeftAlone() {
        assertEquals(
            "{selection:foo}",
            resolvePlaceholders("{selection:foo}", context, selection = "ahoj"),
        )
    }

    /**
     * Review, minor: an offset that fits in an `Int` but is absurd produced a nonsense date —
     * `{date+2147483647m}` came out as 1. 3. 178954945 BC, the sign flipped by overflow inside
     * `GregorianCalendar`. The `Int` boundary was never the line between a typo and a request.
     */
    @Test fun anAbsurdButIntSizedOffsetIsLeftAlone() {
        assertEquals("{date+2147483647y}", resolvePlaceholders("{date+2147483647y}", context))
        assertEquals("{date+2000000000d}", resolvePlaceholders("{date+2000000000d}", context))
        assertEquals("{date-2147483647m}", resolvePlaceholders("{date-2147483647m}", context))
    }

    /**
     * Review, important: the same class of bug the brace guard above exists for.
     *
     * `\d` is `[0-9]` on the JVM and `[\p{Nd}]` under Android's ICU engine, so `{date+٧d}` is a
     * literal in every unit test and a seven-day offset on the phone. No test run from here can
     * catch that by behaviour — only by reading the pattern, which is why this checks the text.
     */
    @Test fun thePatternUsesNoEngineDependentCharacterClass() {
        assertFalse(
            PLACEHOLDER_REGEX.pattern.contains("""\d"""),
            "\\d differs between the JVM and ICU; write the digits out: " + PLACEHOLDER_REGEX.pattern,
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
