// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.expander

import android.content.ClipboardManager
import android.content.Context
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Internal marker for where the cursor should land after a snippet is expanded. Resolved and
 *  stripped out by [helium314.keyboard.expander.TextExpanderController]; never actually typed. */
internal const val CURSOR_MARKER = "\u0000EXPANDER_CURSOR\u0000"

// Every literal brace is escaped, including the one inside the character class. Android's
// regular expressions are ICU-backed and reject a bare `}` when the pattern is compiled, while
// the JVM's engine accepts it — so an unescaped brace here compiles in every unit test and throws
// from this file's static initialiser on the phone, taking the keyboard with it. See
// PlaceholdersTest, which guards the text of this pattern for that reason.
internal val PLACEHOLDER_REGEX = Regex("""\{(date|time|clipboard|cursor)(?::([^\}]*))?\}""")

/**
 * Resolves placeholders in [template] and returns the final text to insert.
 *
 * Supported in this first version: `{date}` / `{date:pattern}` (SimpleDateFormat pattern,
 * defaults to "d. M. yyyy"), `{time}` / `{time:pattern}` (defaults to "HH:mm"), `{clipboard}`
 * (current clipboard text), and `{cursor}` (where the cursor ends up after expansion).
 *
 * `{selection}`, `{input:Label}`, `{choice:a|b|c}` and `{snippet:abbr}` from the full spec are
 * intentionally not implemented yet - they need UI (a prompt dialog) that doesn't fit this first,
 * fully offline-and-instant version. Left as a follow-up.
 */
fun resolvePlaceholders(template: String, context: Context): String {
    val now = Date()
    return PLACEHOLDER_REGEX.replace(template) { match ->
        val name = match.groupValues[1]
        val arg = match.groupValues[2]
        when (name) {
            "date" -> SimpleDateFormat(arg.ifBlank { "d. M. yyyy" }, Locale.getDefault()).format(now)
            "time" -> SimpleDateFormat(arg.ifBlank { "HH:mm" }, Locale.getDefault()).format(now)
            "clipboard" -> readClipboardText(context)
            "cursor" -> CURSOR_MARKER
            else -> match.value
        }
    }
}

private fun readClipboardText(context: Context): String {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
    val clip = clipboard?.primaryClip?.takeIf { it.itemCount > 0 } ?: return ""
    return clip.getItemAt(0).coerceToText(context)?.toString() ?: ""
}
