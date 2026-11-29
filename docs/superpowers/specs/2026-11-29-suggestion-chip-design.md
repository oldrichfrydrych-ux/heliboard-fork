# Snippet suggestion chip — design

**Status:** scope from the feature spec; Olda asked for the remaining Phase 2 features and said to
build what the doc describes, so the calls below are mine unless they quote the spec.

**Spec:** "Keyboard fork – feature specs" (Claude Doc `BK8R52dT3yELmGTTkgpzb6`), **Text expander →
Triggers**, item 3, verbatim:

> **Suggestion chip:** a matching snippet also shows in the suggestion strip with a snippet icon,
> so it can be tapped without remembering the exact abbreviation.

## Intent

The third way to reach a snippet, after typing its trigger and opening the panel. You start typing
`;d`, and the snippet appears above the keyboard where you are already looking — no exact
abbreviation, no panel to open. It is the cheapest of the three to use and the cheapest to build,
because everything it needs now exists.

## Goals

1. While a trigger is being typed, the matching snippet appears in the suggestion strip with the
   snippets icon, showing its trigger and a preview of what it inserts.
2. Tapping it inserts the expansion exactly as the panel does — same code, same revert record,
   same silence towards the personal dictionary.
3. It costs nothing when there is nothing to show.

## Non-goals

- More than one chip at a time. If two triggers share a prefix the first in store order wins and
  the panel is where you choose between them.
- Replacing the panel or the typed trigger. This is a third route to the same insertion.
- Showing a chip for a snippet whose trigger you have not started typing — that is the panel's job.

## Anti-goals

- **A snippet entering the autocorrect candidate list.** A snippet that could be auto-corrected
  *into* the text, without a tap, would be the worst failure this feature could have.
- **Suggestions getting worse.** The chip must not displace dictionary suggestions for an ordinary
  word, and must not run the matcher on keystrokes that cannot match.
- **A chip in a password field.** Unlike a tap in the panel, a chip appears unasked, so it follows
  the automatic-expansion rule rather than the panel's.

## Constraints

- **No `INTERNET` permission, ever**; SPDX GPL-3.0 header on every new file; new code in its own
  package so `git merge upstream/main` stays mergeable (`CLAUDE.md`).
- minSdk 21, Kotlin, views.

## Approaches

**A. An external suggestion view, as the clipboard suggestion already does. (Chosen.)**
`SuggestionStripView.setExternalSuggestionView(view, addCloseButton)` exists for exactly this, and
`ClipboardHistoryManager.getClipboardSuggestionView` is a working example: it inflates a small
layout, puts an icon on the text with `setCompoundDrawablesRelative`, and hands the view to the
strip. The snippets icon already exists from the panel work (`ToolbarKey.SNIPPETS`). Tapping is
an ordinary click listener on our own view, so the suggestion pipeline is not touched at all —
which is what makes the first anti-goal impossible rather than merely avoided.

Its one cost, stated precisely because it narrows the spec's "also shows": an external view
*replaces* the strip's contents, so the chip appears only where the strip would otherwise be
neutral — no dictionary suggestions for what you have typed. For a trigger like `;dk` that is
always, since no dictionary offers anything for a `;`-prefixed token. For a letter-only trigger
like `btw`, whose letters the dictionary does have opinions about, the chip will often not appear
and the trigger still works by typing it out. Making it appear there too means approach B, and
approach B lets autocorrect choose a snippet.

**B. Inject a `SuggestedWordInfo` into `SuggestedWords`.** It would sit alongside real suggestions,
which is closer to the letter of "also shows". But the strip draws words, not icons, so the icon
needs surgery in `SuggestionStripLayoutHelper`; and a snippet in the candidate list is a snippet
autocorrect can choose. That is the anti-goal, for a cosmetic gain.

**C. Extend the panel instead** — no chip, rely on the panel. Rejected: the spec names the chip,
and reaching for a panel is more work than glancing at the strip.

## The calls I made

- **The query is the word before the cursor**, read with `TextExpanderController.panelQuery`, the
  same rule and the same code the panel uses. One rule for "what you have typed", tested once.
- **Matching is a prefix of the trigger, ignoring case.** A chip is a completion: typing `;d` must
  offer `;dk`, and typing `dk` must not. That is deliberately stricter than the panel's `contains`
  filter, because the panel is a list you are browsing and the chip is a guess at what you are
  typing.
- **The shortest matching trigger wins**, and ties break on store order (alphabetical). The
  shortest is the one you are closest to finishing.
- **No chip for an exact trigger match** when the snippet would fire by itself. An immediate
  trigger expands on its own last character, so a chip offering what is about to happen anyway is
  noise.
- **The chip takes priority over the clipboard suggestion** at the call sites they share: a trigger
  being typed now is a stronger signal than something copied minutes ago.
- **No close button.** The clipboard chip has one because it appears unprompted on an empty strip;
  this one disappears as soon as the word stops matching.
- **Refused in password fields**, and when the expander is switched off — it appears unasked, so it
  follows the automatic path, not the panel's.

## What's left to the builder

The chip's layout and how trigger and preview share the line; whether the preview is elided or the
trigger is. The behaviour is specified; the pixels are not.
