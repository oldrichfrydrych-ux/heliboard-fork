// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.expander

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals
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
}
