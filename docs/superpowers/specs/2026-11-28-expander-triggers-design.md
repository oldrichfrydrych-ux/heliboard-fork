# Expander trigger modes — design

**Date:** 2026-11-28
**Branch:** `feat/expander-triggers`, off `main` (`42ca95dc`).
**Spec:** the Text expander → Triggers section of *Keyboard fork – feature specs*
(<https://claude.ai/artifact/BK8R52dT3yELmGTTkgpzb6>). It is a Claude Doc, so it cannot be opened
from a build environment — its Triggers section is quoted verbatim below rather than referenced,
so nobody has to plan without it.

## Intent and why

The expander works, but only one of its trigger modes is built. Today a snippet fires only when a
delimiter follows it: `;dk` does nothing until you add a space. That makes the feature feel like a
dictionary lookup rather than an expander.

The spec, verbatim:

> **Triggers**
> 1. **On delimiter (default):** the abbreviation expands when followed by space, enter or punctuation.
> 2. **Immediate:** it expands as soon as the abbreviation is typed; best with a prefix like `;`.
> 3. **Suggestion chip:** a matching snippet also shows in the suggestion strip with a snippet icon, so it can be tapped without remembering the exact abbreviation.
> 4. Backspace right after an expansion turns it back into the abbreviation.
> 5. Case follows the abbreviation: `;Adr` gives a capitalised expansion.

Only (1) exists. Note that (3) says the chip shows *also* — it is an extra affordance alongside
whichever mode is active, not a third mode — and that (4) and (5) are behaviours of every
expansion rather than modes. So this piece is **one mode plus two behaviours**; (3) is split out,
for reasons under Non-goals.

**Revert is not optional.** Immediate mode fires with no delimiter and no warning, so without an
undo a wrong expansion silently eats what you typed. This design treats (4) as part of (2).

## Goals

1. A snippet can be set to expand immediately, chosen per snippet.
2. Backspace straight after any expansion restores the abbreviation.
3. Typing the trigger capitalised carries that into the expansion — when *you* capitalised it.
4. The expander still costs nothing when it has nothing to do.
5. The expander never writes to or unlearns from the personal dictionary.

## Non-goals

- **The suggestion chip**, spec item 3. Split out on 2026-11-28 after the builder check, because it
  is two problems rather than one:
  - Accepting a chip through upstream's normal pick path (`pickSuggestionManually` →
    `commitChosenWord(COMMIT_TYPE_MANUAL_PICK)`) commits the suggestion's *word string* and feeds it
    to `performAdditionToUserHistoryDictionary`. So `{cursor}`, the case rule and placeholder
    resolution are all lost, **and the expansion — an address, an email, a phone number — is
    learned into the personal dictionary.** Avoiding that needs a second hook in the pick path.
  - The "snippet icon" has nowhere to live. `SuggestionStripLayoutHelper` styles suggestions with
    spans only, its one compound drawable is the more-suggestions hint, and `SuggestedWordInfo.word`
    is a `String`, so no `ImageSpan` can ride along. The only icon-bearing precedent is
    `LatinIME.tryShowClipboardSuggestion` → `setExternalSuggestionView`, which replaces the whole
    strip — a different design from a flagged suggestion.
  It also needs excluding from auto-correction explicitly, or a high-scored chip in the autocorrect
  slot would make the next space apply a delimiter-mode snippet the user never chose.
- **The interactive placeholders** `{input:}`, `{choice:}`, `{snippet:}`, `{selection}`.
- **The snippets toolbar panel and espanso import.**
- **Groups, per-app scope, "save selection as snippet".**
- **A global trigger-mode preference.** Per snippet instead; see Approaches.

## Anti-goals

- **Typing gets slower.** The expander now runs per character rather than per separator.
- **An expansion you cannot take back.**
- **A trigger that can never be typed.** If `;d` expands immediately, `;date` must not become
  unreachable. See The extension rule.
- **Expanding where it must not.** A password field is not a place to paste a stored snippet.
- **Teaching the dictionary.** Neither an expansion nor a revert may add or unlearn a word. Goal 5
  is an anti-goal in disguise: upstream's own reset and revert paths *do* learn and unlearn, so
  this one is about what the hooks must avoid, not merely about what they must do.
- **Corrupting the text.** The one failure mode found in review: rewriting text while a composing
  word is live, and leaving the composer holding the trigger.

## Constraints

1. **A typed letter is composing text, not committed text.** `handleNonSeparatorEvent` ends in
   `setComposingTextInternal(getTextWithUnderline(mWordComposer.getTypedWord()), 1)`
   (`InputLogic.java:1095`); `mConnection.commitCodePoint` happens only on the non-composing branch
   (suggestions off, a word connector, a non-text field). So with suggestions on — the normal case —
   `dk` is live composing text and `mWordComposer` holds it.
2. **`RichInputConnection.deleteTextBeforeCursor` is documented as unsafe in exactly this
   situation**: *"the following is incorrect if the cursor is not immediately after the composition.
   Right now we never come here in this case because we reset the composing state before we come
   here in this case, but we need to fix this."* (`RichInputConnection.java:607-611`.) The expander
   would be the first caller to violate that invariant.
3. **`mWordComposer` is package-private** (`InputLogic.java:115`) and the reset helpers are private,
   so the expander cannot reset the composer itself. This is what shapes the mechanism below.
4. **`SnippetStore.getAll` reads preferences and parses JSON on every call.** Fine once per
   separator; not fine once per keystroke.
5. **Reading the text before the cursor is cheap.** `getTextBeforeCursor` is served from
   `RichInputConnection`'s in-memory cache whenever the requested length fits
   (`Constants.EDITOR_CONTENTS_CACHE_SIZE` is 1024), so it is *not* an IPC per keystroke. An earlier
   draft of this document claimed it was; that was wrong, and the gate below is justified by
   Constraints 4 instead.
6. **`;` is not part of the composing word.** It is punctuation, so typing `;dk` gives a separator
   event for `;` and then a composing word of `dk`. Any matcher that looks only at the composing
   word cannot see the prefix the spec recommends.
7. **Triggers are currently unique by exact string** (`SnippetStore.upsert` removes
   `it.trigger == updated.trigger`).
8. **Stored snippets have no `mode` field**, and `SnippetStore` decodes with
   `ignoreUnknownKeys = true` inside a `runCatching`, so a new field with a default migrates for
   free.
9. minSdk 21; no `INTERNET` permission; GPL-3.0 SPDX header on every new file.

## Approaches

### How an immediate expansion is applied — the decision that shapes everything

An earlier draft had the expander read the text field, delete the trigger and commit the expansion,
from two one-line hooks. The builder check showed that cannot work: by Constraints 1–3 the trigger
is live composing text, deleting it violates a documented invariant, and `mWordComposer` would be
left holding the trigger — so the next space would re-commit it *after* the expansion. That is
visible corruption on the following keystroke, not an edge case.

Four ways out:

- **Chosen: split the decision from the mechanics.** The expander answers a pure question — given
  the text before the cursor, how much of it is composing, the snippets and whether shift was
  pressed, is there an immediate expansion and what does it replace? `InputLogic` performs it, in
  one named private method, because that is where the composer lives. The expander never touches
  the composing state and never reads the dictionary.
- **Rejected: fire only on the non-composing branch.** One line, no composer problem — and
  immediate mode would silently do nothing for ordinary letter triggers whenever suggestions are
  on, which is almost always. The feature would barely exist.
- **Rejected: expand only once the composing word is finished.** That is delimiter mode.
- **Rejected: reach into the composer from the expander.** Constraints 3 forbids it, and widening
  that visibility is a merge cost paid every month.

**The hook budget is therefore revised.** An earlier draft said "three one-line hooks". The honest
figure is: one small private method in `InputLogic` plus three call sites. The anti-goal it was
protecting — logic scattered through upstream — still holds, because every decision stays in the
expander package and the method is mechanical.

### Revert — one sensible way

- **Chosen: a one-slot record in the expander**, with `InputLogic` performing the reversal for the
  same reason as above.
- **Rejected: reuse upstream's `LastComposedWord` / `revertCommit`.** It already does "backspace
  right after a commit undoes it" — but it is wired through the composer and the autocorrect state
  machine, and, decisively for Goal 5, it calls `unlearnWord(..., UnlearnEvent.REVERT)`. Borrowing
  it would make the expander teach the dictionary.

### Per-snippet mode, not global

Chosen by Olda on 2026-11-28. Each snippet carries its own mode, so a short risky trigger stays on
delimiter while `;dk` fires immediately. It also gives a per-snippet way out of the extension
problem: leave the ambiguous one on delimiter. Cost: a new field and a change to what "unique"
means, both cheap, and the migration is free by Constraints 8.

## The design

### Data model

```kotlin
enum class TriggerMode { ON_DELIMITER, IMMEDIATE }

data class Snippet(
    val trigger: String,
    val expansion: String,
    val mode: TriggerMode = TriggerMode.ON_DELIMITER,
)
```

The default is the migration: every snippet stored before this change reads back as
`ON_DELIMITER`, which is what it does today.

### The matcher

`ExpanderEngine` stays pure and gains an immediate counterpart. Shape, not final signatures:

```kotlin
data class ImmediateExpansion(
    val text: String,
    val cursorOffsetFromEnd: Int?,
    /** characters of live composing text the expansion replaces */
    val composingToReplace: Int,
    /** characters of committed text before the composing word it also replaces */
    val committedToReplace: Int,
)

fun immediateMatch(
    textBeforeCursor: CharSequence,
    composingLength: Int,
    snippets: List<Snippet>,
    shiftWasPressed: Boolean,
    resolve: (String) -> String,
): ImmediateExpansion?
```

The two lengths exist because of Constraints 6: `;dk` spans a committed `;` and a composing `dk`,
and the mechanics have to discard those two differently.

The existing `match` keeps its signature and filters to `ON_DELIMITER` snippets.

### The extension rule

In delimiter mode the separator proves the trigger is complete, so longest-match is sound.
Immediate mode has no such proof, and the naive version makes triggers unreachable: with `;d`
immediate, `;date` can never be typed.

**An immediate trigger does not fire while another trigger extends it.** The check is against
**every** snippet, not only the immediate ones: if `;date` is on delimiter and `;d` is immediate,
`;d` must still hold, because the mode of the snippet blocking you is irrelevant to you.
"Extends" means a strictly longer trigger having the candidate as a prefix, compared
case-insensitively, consistent with matching.

**Correction to an earlier draft of this document, found while writing the plan's tests.** That
draft said `;d` "waits while `;date` exists and fires on the first character that rules `;date`
out". That is wrong, and the mistake matters. A trigger only matches when the text *ends with* it,
so once another character arrives the text ends with `;dq` and `;d` is no longer a candidate at
all. The honest statement is that **`;d` never fires while `;date` exists** — not "fires later".

So the rule has two halves:

- **At runtime**, an extended trigger does not fire. That is the safe failure for a store that
  somehow holds the conflict anyway — an imported snippet file, say.
- **At save time, the conflict is refused.** The snippet editor will not let a trigger be set to
  immediate while another trigger extends it, and will not let a trigger be added that would
  extend an existing immediate one. Both directions, or the conflict appears later by the back
  door.

Without the second half, setting `;d` to immediate would appear to do nothing for ever, with no
explanation — exactly the "a trigger that can never be typed" anti-goal. With it, the user is told
at the moment they create the problem.

### Triggers that cannot fire immediately

By Constraints 6 and the mechanism above, an immediate trigger whose last character is a separator
(`;dk.`, `btw `) completes inside `handleSeparatorEvent`, not the character path, so it would never
fire. **Ruling:** the snippet editor refuses `IMMEDIATE` for a trigger ending in a separator, with
a message, rather than the matcher growing a second path. Such a trigger is pathological anyway —
it would fire while you were typing punctuation.

This is the same class of problem as the extension rule, and it gets the same treatment: both are
reasons a trigger could never fire immediately, both are refused at save time, and both are
therefore one pure function rather than two pieces of UI logic —

```kotlin
enum class ImmediateRefusal { ENDS_WITH_SEPARATOR, EXTENDED_BY_ANOTHER }
fun immediateRefusalFor(trigger: String, others: List<Snippet>): ImmediateRefusal?
```

so the rules are tested where every other matching rule is tested, and the settings screen only
renders the answer.

### Case following

Olda's call, 2026-11-28: **use the shift state.** A leading capital counts only when the user
pressed shift, because auto-capitalisation at a sentence start would otherwise capitalise
expansions nobody asked to capitalise — and that would be a behaviour change to existing
delimiter-mode snippets. `InputLogic` already has `inputTransaction.getShiftState()` to hand, and
the composer uses it for the same purpose (`setCapitalizedModeAtStartComposingTime`).

Matching becomes **case-insensitive**, which is itself a change: today `;ADR` does not match `;adr`
at all. Then, applied to the resolved expansion:

| typed trigger | expansion |
|---|---|
| matches the stored trigger exactly | verbatim |
| all cased characters upper, more than one of them | upper-cased |
| first cased character upper, rest matching, **and shift was pressed** | first character upper-cased |
| anything else | verbatim |

The "more than one" guard stops a one-letter trigger meaning ALL CAPS when a capital was meant.

By Constraints 7, `upsert`'s uniqueness becomes case-insensitive: `;adr` and `;Adr` must not both
exist, or the case rule has nothing to compare against.

**Snippets that already collide** are not silently deduplicated — dropping one of the user's
snippets as a side effect of a rule change is not acceptable. Instead: matching prefers an
exact-case match and otherwise takes the first in the store's existing sort order, so behaviour is
deterministic; and the expander settings screen marks a colliding pair so the user can resolve it.

### The performance gate

One cost, by Constraints 4 and 5: the snippet list, not the text read.

1. **Cache the parsed snippets.** `SnippetStore` keeps the last raw JSON string and the list parsed
   from it, re-parsing only when the string differs. `SharedPreferences` serves the string from
   memory, so this needs no invalidation logic and stays correct for every writer, including a
   settings-backup restore.
2. **Gate on the last character.** An immediate trigger can only complete on its own final
   character, so the snapshot also derives the set of those characters. The character path returns
   at once unless the character just typed is in that set — no snippet lookup, no match attempt.
   With `;dk` and `;dnes` stored, only `k` and `s` cost anything.

### Revert

The expander keeps one record, replaced on every expansion and cleared by anything else:

```kotlin
private data class LastExpansion(
    val trigger: String,
    val inserted: String,
    /** where the cursor was left inside [inserted]; its length when at the end */
    val cursorWithin: Int,
)
```

`cursorWithin` exists because of `{cursor}`: the cursor deliberately lands *inside* the inserted
text, so a check of only the text *before* the cursor can never match for such a snippet, and
revert would silently not apply. The check therefore looks at both sides of the cursor.

Revert replaces `inserted` with `trigger` and clears the record. The hook **returns true** so
`InputLogic` skips its own deletion for that keystroke, and — Goal 5 — performs no `unlearnWord`.
Any character commit, any expansion and any failed check clear the record, so a revert can only
ever undo the expansion that just happened. The record covers the expansion and not the separator
that triggered it, so reverting `;dk ` leaves `;dk `.

### Where it must not expand

**My call, not in the spec:** nothing expands when the field is a password field (the `InputType`
password, visible-password and web-password variations). The spec's privacy section only forbids
*learning* there, but pasting a stored snippet into a password box is the same class of mistake,
and the check sits next to the existing enabled check.

### Files

| File | Change |
|---|---|
| `expander/Snippet.kt` | `TriggerMode`, the new field |
| `expander/ExpanderEngine.kt` | `immediateMatch`, the extension rule, the case rule, mode filtering |
| `expander/SnippetStore.kt` | parsed-snapshot cache, last-character set, case-insensitive uniqueness |
| `expander/TextExpanderController.kt` | the immediate decision, the record and its revert decision, the password check |
| `latin/inputlogic/InputLogic.java` | one private method and three call sites |
| `settings/screens/ExpanderScreen.kt` | per-snippet mode control, the extension-rule note, the separator-trigger refusal, the collision marker |

## Testing

`ExpanderEngine` is pure and **has no tests at all today**, though its own KDoc says it was
separated from the controller "so it can be tested without any Android input-connection machinery
involved". Closing that comes first: both new behaviours change the same matching path.

- **`ExpanderEngineTest`**: today's delimiter behaviour, as a regression net written *before* any
  change; longest match; the word-boundary rule; immediate matching across the committed/composing
  split; the extension rule including the cross-mode case; every row of the case table, with and
  without shift; `{cursor}` offsets.
- **`SnippetStoreTest`**: a stored snippet with no `mode` reads as `ON_DELIMITER`; the cache
  re-parses when the raw string changes and not otherwise; the derived last-character set;
  case-insensitive uniqueness; a pre-existing collision resolving deterministically.
- **Revert** is testable at the record level — does a given record plus surrounding text revert —
  including the `{cursor}` case, with no input connection involved.
- **Not unit-testable, and on a device checklist:** the three call sites, the composer reset leaving
  no stale word, the password check, dictionary neutrality (type an immediate trigger, then check
  the personal dictionary screen does not contain it or the trigger).

## What is left to the builder

- Where exactly the three call sites go, and what the composer reset is: the requirement is that
  the composing text is **discarded rather than committed**, the composer is reset, no dictionary
  write or unlearn happens, and only then is the expansion committed. `resetComposingState`,
  `resetEntireInputState` and a bare `setComposingText("")` are the candidates; they differ in
  their side effects, and the choice needs reading those.
- Whether returning true from the backspace hook is enough for `InputLogic` to skip its deletion,
  or the event has to be consumed earlier.
- How the mode control looks in the snippet editor — a two-chip row like the theme editor's.
- The order of work. Recommended: the regression tests on the engine as it stands, then the data
  model and the cache, then immediate mode with the extension rule, then revert, then case.
