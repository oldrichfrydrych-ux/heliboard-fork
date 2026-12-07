# The remaining non-interactive placeholders — design

**Status:** scope from the feature spec; Olda asked for the rest of Phase 2 and to build what the
doc describes, so the calls below are mine unless they quote the spec.

**Spec:** "Keyboard fork – feature specs" (Claude Doc `BK8R52dT3yELmGTTkgpzb6`), **Text expander →
Placeholders**. Three rows of that table are not implemented:

| Placeholder | Inserts |
|---|---|
| `{date+7d}` | A date relative to today |
| `{selection}` | The selected text, for wrapping it |
| `{snippet:abbr}` | Another snippet, nested |

`{input:Label}` and `{choice:a\|b\|c}` are the table's other two gaps and are **not** in this
design: they need a form inside the keyboard, which is its own piece of work. These three need no
UI at all, which is why they go together.

## Intent

Finish the placeholder table except for the two that need a form. Each of these three is small on
its own and none of them has anywhere else to live.

## Goals

1. `{date+7d}` inserts a date offset from today; `-` works as well as `+`, and days, weeks, months
   and years are all offsets. It composes with a format: `{date+7d:d. M. yyyy}`.
2. `{selection}` inserts the text that was selected, so a snippet can wrap it.
3. `{snippet:abbr}` inserts another snippet's expansion, resolved, in place.
4. Nothing in the table that already works changes.

## Non-goals

- `{input:Label}` and `{choice:a|b|c}`.
- Offsets on `{time}`. The spec gives the relative form only for dates, and a time an hour from
  now is not something a snippet wants.
- Arithmetic beyond a single offset: no `{date+1m-3d}`.

## Anti-goals

- **A snippet that can hang the keyboard.** `{snippet:a}` inside snippet `a` is a cycle, and the
  resolver runs on the typing path.
- **A placeholder that silently eats text.** An unknown or unresolvable placeholder must survive
  as written, as the current resolver already does for `{input:…}`.
- **Another Android-only regex failure.** The last one crashed every expansion for the life of the
  feature; the pattern here gains two groups and must keep every literal brace escaped.

## Constraints

- **No `INTERNET` permission, ever**; SPDX GPL-3.0 headers; new work inside `expander/`
  (`CLAUDE.md`).
- The resolver is called on the typing path, so resolution stays allocation-light and bounded.
- minSdk 21: `java.util.Calendar`, not `java.time`.

## Approaches

**A. Extend the one resolver. (Chosen.)** `resolvePlaceholders` already owns the pattern and the
`when` over placeholder names; these three are two new names and one new group. The resolver gains
optional parameters for what it cannot read itself — the selected text, and the snippet list for
nesting — defaulting to "nothing", so a caller that has neither is unchanged and `{selection}`
simply resolves to empty for it.

**B. A second resolver for the "needs context" placeholders.** Two patterns over the same text,
two places for a brace to go wrong, and a snippet containing both kinds resolved in two passes
whose order matters. No.

## The calls I made

- **`{selection}` is reachable from the snippets panel only**, and that is the whole flow: select
  text, open the panel, tap a snippet. Typing a trigger means no selection, and the suggestion
  chip needs a non-empty query, which a selection rules out. Documented rather than worked around
  — "select, then open the panel" is how wrapping works.
- **The offset syntax is `+`/`-`, digits, and one of `d`, `w`, `m`, `y`**, between the name and the
  optional format: `{date+7d}`, `{date-1w:yyyy}`. The spec gives `+7d`; the rest is the obvious
  closure of it, and `w`/`m`/`y` cost one `when` branch each.
- **Nesting is depth-limited to 5 and a cycle resolves to nothing.** A limit is not optional on
  the typing path. Five is deeper than any snippet anybody writes by hand, and the alternative —
  tracking the visited set — is more code for a case that cannot happen in a store this user
  maintains by hand.
- **`{snippet:abbr}` matches the trigger case-insensitively**, like every other trigger comparison
  in this feature.
- **An unknown snippet abbreviation leaves the placeholder as written**, like an unimplemented
  placeholder, so a typo is visible rather than silently blank.

## What's left to the builder

Nothing in the behaviour. The date format strings for each offset unit are `SimpleDateFormat`'s
and already fixed by the existing default.
