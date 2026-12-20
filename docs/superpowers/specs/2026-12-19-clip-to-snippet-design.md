<!-- SPDX-License-Identifier: GPL-3.0-only -->
# Snippet from a clipboard entry (F8) — design

**Date:** 2026-12-19  **Size:** small change

## Intent

Assignment item F8, in full: *"Snippet ze schránky. Akce u položky historie schránky otevře
dialog nového snippetu s předvyplněným textem."*

A useful piece of text is often already in the clipboard history when the user realises they will
need it again. Today turning it into a snippet means opening settings, tapping Add, and retyping or
re-pasting the text. F8 removes that: one tap at the entry, and the new-snippet dialog is already
holding the text.

## Goals

- A per-entry action in the clipboard history that opens the new-snippet dialog with the entry's
  text already in the expansion field.
- The snippet it saves is an ordinary snippet: the same duplicate-trigger check, the same trigger
  modes, the same optional name and folder as one added from settings.
- Cancelling saves nothing, and the clipboard entry is untouched either way.

## Non-goals

- Choosing the trigger for the user. A trigger is short and personal; guessing one would be wrong
  more often than right, and a wrong guess is harder to notice than an empty field.
- Editing the text before it becomes a snippet, beyond what the dialog's own field allows.
- An action for image entries. They have no text.
- Import and export of snippets. That is F9.

## Anti-goals

What would make this a failure even if it worked:

- **The pin gesture changes.** A long press on a clipboard entry pins it, upstream behaviour the
  user relies on daily. F8 must not add a step to it.
- **The clipboard text ends up somewhere it can be read from outside the app**, or stays in memory
  after the dialog has it.
- **The action appears where it cannot do anything** — the expander switched off, an image entry —
  and taps do nothing.

## Constraints

- **The dialog cannot live in the keyboard.** An IME window is `FLAG_NOT_FOCUSABLE`, so a view it
  hosts cannot hold input focus and an `EditText` inside the keyboard never receives key events
  (the finding F7 is built on, `docs/superpowers/specs/2026-12-19-snippet-form-design.md`). A
  trigger has to be typed, so the dialog runs in the settings activity and the keyboard closes.
- **`SettingsActivity` and `SettingsActivity2` are `exported="true"`** (`AndroidManifest.xml:79`,
  `:91`). Clipboard text must therefore not travel in an `Intent` extra: any app could then
  pre-fill the dialog, and the extra passes through the system's activity manager. The IME and the
  settings activity share one process — the manifest declares no `android:process` — so a
  process-wide holder carries it instead, readable by nothing outside the app.
- `ClipboardAdapter.kt`, `ClipboardHistoryView.kt`, `OnKeyEventListener.kt`,
  `clipboard_entry_key.xml`, `SettingsActivity.kt` and `SettingsNavHost.kt` are upstream files;
  `ExpanderScreen.kt` is fork-new. Keep the upstream edits to hooks, per CLAUDE.md.
- New strings go to `values/strings.xml` and the four English variants (`-rGB`, `-rAU`, `-rCA`,
  `-rIN`) only. No Czech, no other locale, nothing in `fastlane/`.

## Approaches

| | how the action is reached | why not |
|---|---|---|
| **A — an icon at the entry** *(chosen)* | a small `+` at the right of each text entry, shown only when the expander is on | — |
| B — a long-press menu | long press offers Pin / New snippet | breaks an anti-goal: pinning, which the user does often, would cost an extra tap for ever |
| C — an armed toolbar key | a key in the clipboard strip arms "the next tap makes a snippet" | a hidden mode with no sign of being armed; the assignment asks for an action *at the entry* |

A is the only one of the three where the action is visible at the entry it belongs to, which is
what the assignment asks for. Its cost is a little width taken from the entry's text on narrow
screens.

## How it works

1. Each text entry in the clipboard history gets a `+` icon (`ic_plus`, upstream) at its right,
   sized like the pin icon. It is shown only when the expander is enabled and the entry has text;
   image entries and a switched-off expander show nothing, so there is no tap that does nothing.
2. Tapping it hands the entry's text to a process-wide holder in the fork's own package, then
   sends `KeyCode.SETTINGS` through the keyboard's existing action listener. That is the path the
   keyboard already uses to leave for settings (`InputLogic.java:802` → `LatinIME.launchSettings`),
   so committing what is typed, hiding the keyboard and closing it are not re-implemented here.
3. `SettingsActivity` takes the text out of the holder once, before it composes — the holder is
   emptied by that read, so the text is held for as long as it takes to open a dialog and no
   longer. With text in hand it starts the nav host on the Text expander screen rather than the
   main one.
4. The Text expander screen opens its existing new-snippet dialog with the text in the expansion
   field and the trigger field empty and focused. Saving goes through `SnippetStore.upsert` like
   any other snippet; cancelling writes nothing.
5. Back from that screen leaves the activity, because the user came from the keyboard rather than
   from the settings tree.

## Left to the builder

- Where exactly the icon sits in `clipboard_entry_key.xml` and which `ColorType` tints it.
- Whether the holder is one object with two functions or a field on an existing fork object.
- The wording of the icon's content description, within the string rules above.

## Verification

The settings half cannot be tested from a container: the project has no Compose test
dependencies, and `SettingsActivity` is a Compose activity. What is testable without a phone is the
holder and the rule for when the action is offered, both pure Kotlin. The rest — the icon
appearing, the dialog opening pre-filled, the saved snippet expanding — is checked on the phone.
