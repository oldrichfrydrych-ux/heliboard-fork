# Snippets panel — design

**Status:** scope taken from the feature spec; Olda chose "do as the doc describes" rather than a
design conversation, so every call below is mine unless it quotes the spec. The concern I would
have raised is in *Search*.

**Spec:** "Keyboard fork – feature specs" (Claude Doc `BK8R52dT3yELmGTTkgpzb6`), section **Text
expander → Managing snippets**, first bullet, verbatim:

> A snippets panel in the toolbar, next to the clipboard, to search and tap-insert.

The other four bullets of that section — "Save as snippet" from a selection, groups and per-app
scope, a placeholder-filled preview before saving, JSON and espanso import — are separate items
of Phase 2 and are **not** in this design.

## Intent

The expander only works if you remember the abbreviation. Everything built so far rewards
memory: you type `;dk` and it fires. A snippet you half-remember, or wrote three weeks ago, is
unreachable from the keyboard — you have to leave the app and open the settings screen to look.
This gives the keyboard itself a place to show you what you have.

## Goals

1. A panel, opened from a toolbar key, that lists every snippet with its trigger and expansion.
2. Tapping one inserts its expansion into the field, behaving exactly as typing its trigger would
   — placeholders resolved, `{cursor}` honoured, backspace right after it reverts.
3. Narrowing the list by what you have already typed, so a half-remembered trigger still gets you
   there (see *Search*).
4. It looks like the other two panels and obeys the theme, the keyboard height, one-handed mode
   and the motion settings, because it is built out of the same parts.

## Non-goals

- The other four "Managing snippets" bullets.
- Editing, adding or deleting a snippet from the panel. The panel is for insertion; the settings
  screen remains where snippets are managed. A key in the bottom row can get you there later.
- Recently-used or most-used ordering. Store order (alphabetical by trigger, which
  `SnippetStore.upsert` already maintains) is the whole sort.

## Anti-goals

Things that would make this a failure even if it worked:

- **Typing gets slower.** The panel must cost nothing at all while it is closed. No work on any
  keystroke, no listener, no extra read.
- **An insertion that behaves differently from a typed trigger.** Two code paths that resolve
  placeholders differently, or a `{cursor}` snippet that lands the cursor somewhere else, would
  make the feature untrustworthy.
- **The keyboard crashing or vanishing.** Fresh in mind: the expander crashed every expansion for
  its whole life because a regex compiled on the JVM and not on Android. The panel's insertion
  must go through the same, now-tested path rather than a second one.

## Constraints

From `CLAUDE.md`, verbatim where they bind this work:

- **No `INTERNET` permission, ever.** Snippets stay on the device.
- **Keep HeliBoard's GPL-3.0 license and notices intact** — every new file carries the SPDX header.
- **New features live in their own files/modules**, so `git merge upstream/main` stays mergeable.
- minSdk 21; Kotlin; views, not Compose, for anything inside the keyboard window.

The last one is the tension in this design. A third keyboard panel cannot be built without
registering it where the other two are registered, and that means small edits to eight upstream
files. They are all one or two lines each — a constant, an enum case, a `when` branch, a
`ViewStub` — and every piece of real code lives in `expander/panel/`. That is the bargain, and it
is the same one the two existing panels made.

## Approaches

**A. A third utility panel, like emoji and clipboard. (Chosen.)**
HeliBoard already shows a full-size view in place of the keyboard twice over, driven by
`LayoutDirective.Utility` and a `ViewStub` in `main_keyboard_frame.xml`. Taking the same route
means the panel inherits the keyboard's width and height calculation, the theme's panel surface
colour, one-handed mode, the bottom row with its `ALPHA` key to come back, and the sheet-raise
animation added in the motion work. The cost is the registration edits listed above.

**B. A dialog or popup over the keyboard.** No `Utility` layout, no `ViewStub`, so almost no
upstream edits. But the keyboard window is itself a `Dialog`, and a second window over it gets
none of the theming, sizing or one-handed behaviour for free; every one of those would be
hand-rolled, and would drift from the other panels as upstream changes them. More new code, worse
result.

**C. Do the suggestion chip instead** (spec trigger 3: a matching snippet appears in the
suggestion strip). Much cheaper, and it solves the same "can't remember it" problem while you are
typing. It does not solve browsing — you cannot see what you have without typing a guess first —
and it is a separate spec item with its own place in the strip. Worth building, but it is not this.

## The calls I made

- **Search is a filter on the word before the cursor.** Type `;d`, open the panel, and it lists
  only snippets whose trigger or expansion contains `;d`; tap one and it replaces that `;d`. With
  nothing typed, the panel lists everything. The panel shows what it is filtering on, and says so
  when nothing matches.
- **Why not a search box:** a text field inside the keyboard cannot be typed into without the IME
  routing its own key events into its own view, and there are no letter keys on the panel to type
  with — the panel replaces the keyboard. That is a real piece of machinery (Gboard-style
  search-with-keyboard), not a text field, and it is worth its own item once the panel exists. The
  word before the cursor is where the query already is, and HeliBoard's inline emoji search takes
  exactly this route.
- **Insertion goes through `InputLogic`**, mirroring the immediate-trigger path: the expander
  decides what to replace and what to insert, `InputLogic` performs it, and the revert record is
  set the same way so backspace works. The panel never touches the input connection itself.
- **Key code `-214`**, the next free value in the `IME_UI_MODE_*` family beside `EMOJI` (-212) and
  `CLIPBOARD` (-213).
- **No strip of its own.** The clipboard panel has a strip above it holding toolbar keys;
  `raiseSheet(inputView, sheet, strip)` — added by the motion work, so ours to change — takes a
  nullable strip instead, and the panel's header lives inside its own layout. One fewer upstream
  file, one fewer thing to theme.
- **The bottom row is `KeyboardElement.CLIPBOARD_BOTTOM_ROW`**, reused as-is. It is a row of
  space, enter, backspace and `ALPHA`; nothing about it is clipboard-specific, and `ALPHA` is how
  you leave the panel.
- **Returning to the alpha keyboard after an insertion** follows the clipboard panel's existing
  setting rather than inventing one: insert, then go back to typing.

## What's left to the builder

Row layout and spacing, the empty-list and no-match copy, the icon drawable, and how the trigger
and expansion are laid out within a row. The plan names the files and the behaviour; the pixels
are not specified and do not need to be.
