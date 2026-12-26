# Edits of selected text, and sending it to Iter and Lente (T8) — design

**Status: approved by Olda on 2026-12-26, built the same day.**

## Intent

Select a piece of text, tidy it with one or two taps, or send it off as a task or an event, without
leaving the field by hand.

## What reading the code added

1. **Changing case** already works, but only through Shift: with text selected, each press moves on to
   lower case, Each Word Capitalised, UPPER CASE, and the original if it was mixed. Nothing on screen
   says so.
2. **Pasting already drops formatting.** The keyboard's paste key and the clipboard history both
   insert plain characters whenever the clipboard holds text, so there is nothing to add. A test will
   pin it. Paste in the app's own menu is outside the keyboard's reach.
3. **Undo is only a request.** The Undo key sends Ctrl+Z, and it is up to the app what that does, or
   whether it does anything. That is not enough for "one step back, always".
4. **Iter and Lente both take text already.** Each accepts a plain-text share and opens its own form
   filled in. The versions on the phone do too, so nothing is missing in either app.

## What it does

A new key in the toolbar, **Edit text**, replaces the suggestion strip with a row of buttons:

| button | what it does to the selected text |
|---|---|
| Aa | the same change of case as Shift |
| No accents | "příliš" becomes "prilis" |
| Tidy spaces | see below |
| Task | opens Iter with the text filled in |
| Event | opens Lente with the text filled in |
| Undo | takes back the last edit; shown once there is one |

- **With nothing selected** the row only says to select some text first, and no button is there to tap.
- The edited text stays selected, so edits can follow one another. The row goes away with the back
  arrow in it, with the first typed letter, or when the field changes.
- **Task** and **Event** are shown only if the app is installed. The release version is used, and the
  debug one only if there is no other. Nothing is saved until Olda confirms it in that app.
- In a password field the row offers nothing, so a password cannot be sent anywhere.

**No accents** removes only the marks used with Latin, Greek and Cyrillic letters. Other scripts, where
such marks are vowels, stay as they are, and so do letters such as "ł" or "ß" that are not a letter
with a mark.

**Tidy spaces** turns runs of spaces, tabs and non-breaking spaces into one space, removes spaces at
the ends of lines and invisible zero-width characters outside emoji, and leaves at most one blank line
between paragraphs. Line breaks stay. A space at the edge of the selection is not removed, or two
words would run together.

**Undo.** The keyboard remembers what an edit replaced. As long as the edited text is still in its
place, Undo puts the original back in one step, once for each edit, and so does the ordinary Undo
key. Once something else has changed there, the Undo key works as it does today. The remembered text
is kept in memory only and forgotten when the field changes.

**Limits.** An edit replaces the text with plain characters, so bold or a link inside the selection is
lost; undo brings back the characters but not the formatting. A selection over 100 000 characters is
left alone, as it is for the change of case today.

## Privacy

Text leaves the keyboard only on a tap on Task or Event, and only to that one app: the intent names
its package. No new permission. Nothing is stored or logged.

## Where the code goes

- new `textedit/`: `TextEdits.kt` (the changes themselves), `EditHistory.kt` (undo),
  `TextEditing.kt` (the edits on the field), `TextEditRow.kt` (the row), `SendTo.kt` (which app, and the
  intent), `EditTextKey.kt` (switches the key on once)
- upstream, hooks only: one toolbar key and its code, showing the row where the strip already gives
  way to the snippet form, and one call each in `InputLogic` for replacing the selection and for Undo
- the new key is switched on once in the toolbar of an existing user, like the clipboard search was
- new texts in Czech, English and the four `en-r` variants

## Tests

Written first. Accents: Czech, combining marks, other scripts, emoji. Spaces: tabs, non-breaking,
line ends, blank lines, the edges of the selection. Edits: nothing selected changes nothing, undo
after one and after two edits, undo after the text has changed. Sending: app missing, debug version
only, both, password field, and that no intent leaves without a tap. Paste of formatted text stays
plain.

Then in the emulator, and last on the phone by hand.

## Not in this phase

Joining lines broken by a PDF, editing without a selection, translating or rewriting, choosing the
date or list in the keyboard, and any change in Iter or Lente.

## Decided by Olda, 2026-12-26

1. **One key with a row of buttons**, not five separate toolbar keys. Separate keys save a
   tap, but the toolbar is already full and their icons would be hard to tell apart.
2. **Whole selection to Iter and Lente**: the first line is not split from the rest, and
   each app sorts the text in its own way.
