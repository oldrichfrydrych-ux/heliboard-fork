// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.expander

import android.content.ClipboardManager
import android.content.Context
import java.text.SimpleDateFormat
import java.util.Calendar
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
internal val PLACEHOLDER_REGEX =
    Regex("""\{(date|time|clipboard|cursor|selection|snippet)([+\-]\d+[dwmy])?(?::([^\}]*))?\}""")

/**
 * How deep `{snippet:abbr}` may nest before the chain is cut.
 *
 * A limit rather than cycle detection: `{snippet:a}` inside snippet `a` is a cycle, this resolver
 * runs on the typing path, and a depth counter is one `Int` where a visited set is an allocation
 * per expansion. Five is deeper than anything written by hand.
 */
internal const val MAX_SNIPPET_NESTING = 5

/**
 * Resolves placeholders in [template] and returns the final text to insert.
 *
 * Supported: `{date}` / `{date:pattern}` (SimpleDateFormat pattern, defaults to "d. M. yyyy"),
 * with an optional offset — `{date+7d}`, `{date-1w:yyyy}`, where the unit is one of `d`, `w`, `m`,
 * `y`; `{time}` / `{time:pattern}` (defaults to "HH:mm"); `{clipboard}`; `{cursor}` (where the
 * cursor ends up after expansion); `{selection}`, the text given as [selection]; and
 * `{snippet:abbr}`, another snippet from [snippets] resolved in place.
 *
 * Both new parameters default, so a caller with neither is unchanged and `{selection}` simply
 * resolves to empty for it — which is what a snippet written for wrapping does when it is typed
 * rather than tapped with something selected.
 *
 * `{input:Label}` and `{choice:a|b|c}` are still not implemented: they need a form inside the
 * keyboard. Like any unknown placeholder they survive as written rather than vanishing.
 */
fun resolvePlaceholders(
    template: String,
    context: Context,
    selection: CharSequence? = null,
    snippets: List<Snippet> = emptyList(),
): String = resolve(template, context, selection, snippets, depth = 0)

private fun resolve(
    template: String,
    context: Context,
    selection: CharSequence?,
    snippets: List<Snippet>,
    depth: Int,
): String {
    val now = Date()
    return PLACEHOLDER_REGEX.replace(template) { match ->
        val name = match.groupValues[1]
        val offset = match.groupValues[2]
        val arg = match.groupValues[3]
        // Only a date takes an offset. `{time+1d}` is nonsense, and quietly dropping the `+1d`
        // would be the placeholder eating text the user typed; left whole, the mistake is visible.
        if (offset.isNotEmpty() && name != "date") return@replace match.value
        when (name) {
            "date" -> {
                val at = shift(now, offset) ?: return@replace match.value
                SimpleDateFormat(arg.ifBlank { "d. M. yyyy" }, Locale.getDefault()).format(at)
            }
            "time" -> SimpleDateFormat(arg.ifBlank { "HH:mm" }, Locale.getDefault()).format(now)
            "clipboard" -> readClipboardText(context)
            "cursor" -> CURSOR_MARKER
            "selection" -> selection?.toString() ?: ""
            "snippet" -> nested(match.value, arg, context, selection, snippets, depth)
            else -> match.value
        }
    }
}

/**
 * [now] moved by [offset] — `+7d`, `-1w` — or null when the offset cannot be applied, which leaves
 * the caller to keep the placeholder as written.
 *
 * `Calendar`, not `java.time`: minSdk is 21. An amount too large for an `Int` is the null case,
 * not a clamp, because `{date+99999999999999d}` is a typo rather than a request.
 */
private fun shift(now: Date, offset: String): Date? {
    if (offset.isEmpty()) return now
    val amount = offset.substring(1, offset.length - 1).toIntOrNull() ?: return null
    val field = when (offset.last()) {
        'd' -> Calendar.DAY_OF_YEAR
        'w' -> Calendar.WEEK_OF_YEAR
        'm' -> Calendar.MONTH
        else -> Calendar.YEAR
    }
    return Calendar.getInstance().apply {
        time = now
        add(field, if (offset.first() == '-') -amount else amount)
    }.time
}

/**
 * The snippet [abbreviation] names, resolved — its own placeholders included.
 *
 * Three answers, each deliberate: an unknown abbreviation gives back [literal], so a typo is
 * visible rather than silently blank; a chain deeper than [MAX_SNIPPET_NESTING] gives nothing,
 * which is how a cycle ends; and anything else recurses, so a nested snippet's `{date}` resolves
 * like any other.
 */
private fun nested(
    literal: String,
    abbreviation: String,
    context: Context,
    selection: CharSequence?,
    snippets: List<Snippet>,
    depth: Int,
): String {
    if (depth >= MAX_SNIPPET_NESTING) return ""
    val snippet = snippets.firstOrNull { it.trigger.equals(abbreviation, ignoreCase = true) }
        ?: return literal
    return resolve(snippet.expansion, context, selection, snippets, depth + 1)
}

private fun readClipboardText(context: Context): String {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
    val clip = clipboard?.primaryClip?.takeIf { it.itemCount > 0 } ?: return ""
    return clip.getItemAt(0).coerceToText(context)?.toString() ?: ""
}
