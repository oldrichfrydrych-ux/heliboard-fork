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
// `[0-9]`, not `\d`, for the same reason the braces are escaped: `\d` is `[0-9]` on the JVM and
// `[\p{Nd}]` under Android's ICU engine, so `{date+٧d}` would be a literal in every unit test here
// and a seven-day offset on the phone. The pattern test guards both rules by reading this text,
// because no test run off a device can catch either by behaviour.
internal val PLACEHOLDER_REGEX =
    Regex("""\{(date|time|clipboard|cursor|selection|snippet)([+\-][0-9]+[dwmy])?(?::([^\}]*))?\}""")

/**
 * How deep `{snippet:abbr}` may nest before the chain is cut.
 *
 * A limit rather than cycle detection: `{snippet:a}` inside snippet `a` is a cycle, this resolver
 * runs on the typing path, and a depth counter is one `Int` where a visited set is an allocation
 * per expansion. Five is deeper than anything written by hand.
 */
internal const val MAX_SNIPPET_NESTING = 5

/**
 * How many nested snippets one expansion may substitute in total.
 *
 * [MAX_SNIPPET_NESTING] bounds the chain and **not the work**: nothing stops one body holding ten
 * `{snippet:…}`, and ten references five deep is `10⁵` regex replaces on the typing path — the
 * spec's "a snippet that can hang the keyboard", reached with no cycle at all. This bounds the
 * total, whatever shape the fan-out has.
 */
internal const val MAX_SNIPPET_SUBSTITUTIONS = 64

/**
 * Beyond this an offset is a typo rather than a request.
 *
 * Not just a sanity bound: `GregorianCalendar.add` does `year += amount` on an `Int`, so
 * `{date+2147483647m}` overflowed to 1. 3. 178954945 **BC** — a negative offset producing a date
 * in the past's past, silently. The `Int` boundary alone was never the line between a typo and a
 * request.
 */
private const val MAX_DATE_OFFSET = 10_000

/** The substitutions left in one expansion, so the budget is shared by every branch of it. */
private class Budget(var left: Int = MAX_SNIPPET_SUBSTITUTIONS)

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
 * `{input:Label}` and `{choice:a|b|c}` are not resolved here: they are answered by the form the
 * keyboard shows on expansion, and this resolver runs on the template once the answers have been
 * substituted into it. See `expander/form/`. A single-option `{choice:}` is substituted before this
 * runs, since one option is not a question. Anything this resolver does not know -- including a
 * form placeholder in a nested snippet, which is substituted after the form was parsed -- survives
 * as written rather than vanishing.
 */
fun resolvePlaceholders(
    template: String,
    context: Context,
    selection: CharSequence? = null,
    snippets: List<Snippet> = emptyList(),
): String = resolve(template, context, selection, snippets, Date(), depth = 0, budget = Budget())

/**
 * [now] is taken once for the whole expansion and threaded through, so a nested snippet's `{time}`
 * cannot land a minute after the outer one's — or its `{date}` a day after, across midnight.
 */
private fun resolve(
    template: String,
    context: Context,
    selection: CharSequence?,
    snippets: List<Snippet>,
    now: Date,
    depth: Int,
    budget: Budget,
): String {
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
            // An argument here means nothing, and dropping it would be the same mistake the
            // offset guard above exists to prevent.
            "selection" -> if (arg.isNotEmpty()) match.value else selection?.toString() ?: ""
            "snippet" ->
                nested(match.value, arg, context, selection, snippets, now, depth, budget)
            else -> match.value
        }
    }
}

/**
 * [now] moved by [offset] — `+7d`, `-1w` — or null when the offset cannot be applied, which leaves
 * the caller to keep the placeholder as written.
 *
 * `Calendar`, not `java.time`: minSdk is 24, and `java.time` arrived in API 26, so it would need
 * core library desugaring that this build does not enable. An amount too large for an `Int` is the
 * null case, not a clamp, because `{date+99999999999999d}` is a typo rather than a request.
 */
private fun shift(now: Date, offset: String): Date? {
    if (offset.isEmpty()) return now
    val amount = offset.substring(1, offset.length - 1).toIntOrNull() ?: return null
    if (amount > MAX_DATE_OFFSET) return null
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
 * visible rather than silently blank; a chain cut by [MAX_SNIPPET_NESTING] or
 * [MAX_SNIPPET_SUBSTITUTIONS] gives nothing, which is how a cycle ends; and anything else
 * recurses, so a nested snippet's `{date}` resolves like any other.
 *
 * **The lookup comes before the limits.** With the depth check first, an unknown abbreviation at
 * the boundary vanished — breaking the "a typo stays visible" rule in the one place it is hardest
 * to notice, and for something that is not a cycle. Only a chain genuinely cut resolves to nothing.
 */
private fun nested(
    literal: String,
    abbreviation: String,
    context: Context,
    selection: CharSequence?,
    snippets: List<Snippet>,
    now: Date,
    depth: Int,
    budget: Budget,
): String {
    val snippet = snippets.firstOrNull { it.trigger.equals(abbreviation, ignoreCase = true) }
        ?: return literal
    if (depth >= MAX_SNIPPET_NESTING || budget.left <= 0) return ""
    budget.left--
    return resolve(snippet.expansion, context, selection, snippets, now, depth + 1, budget)
}

private fun readClipboardText(context: Context): String {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
    val clip = clipboard?.primaryClip?.takeIf { it.itemCount > 0 } ?: return ""
    return clip.getItemAt(0).coerceToText(context)?.toString() ?: ""
}
