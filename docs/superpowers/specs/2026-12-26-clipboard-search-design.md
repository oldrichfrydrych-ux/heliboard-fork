# Clipboard search and recognised parts (T5) — design

**Status: approved by Olda on 2026-12-26. All three steps are built.**

## Intent

Find an older clip without scrolling, and paste only the part that is needed: the code out of a
message, the account number out of an invoice.

## What reading the code added

1. **Deleting by position is unsafe today, not only with a filter.** The row asks for its position
   when the swipe ends, and the list may have changed since. The id is already on the row.
2. **"Clear history" reports the wrong rows.** It removes every unpinned clip but tells the list that
   one unbroken block went. With "pinned first" switched off, a pinned clip can sit in the middle.
3. **Pasting a clip that is gone crashes.** The lookup by id takes the first match and throws when
   there is none.
4. **The emoji search cannot simply be reused.** It hands its result back in a broadcast that writes
   the chosen text to the log. A clip must never be logged.
5. **A clip that is recognised whole needs no button.** Tapping the row already pastes it.

## Step 1: by id

`ClipboardDao` gets removal and the pinned check by id, and the lookup by id returns nothing when
the clip is gone. `ClipboardHistoryRecyclerView` uses the id on the row. The index versions go, so
nothing can call them by mistake.

"Clear history" reports its removed rows one block at a time. Both are tested before any filter
exists.

## Step 2: search

A magnifier in the clipboard toolbar opens a search window above the keyboard, the way the emoji
search does. The full keyboard stays, so swiping and suggestions work in the search field.

- The window lists the matching clips. Tap pastes, a left swipe deletes and a long press pins, as in
  the panel. It uses the panel's own row and adapter over a filtered list.
- Case and diacritics do not matter: "prilis" finds "Příliš". Several words must all be present, in
  any order. Only text is searched; images are not shown while a query is typed.
- The query is not learned and not stored. The field asks for incognito.
- The chosen clip is kept in memory by id and pasted once the original field is active again. If a
  different app or field comes back, **nothing is pasted**.
- On a locked screen the magnifier is hidden.

**Considered and rejected:** typing into the keyboard's own strip, as the snippet form does. It
stays in one window, but the letters take the whole keyboard and leave one row for results, with no
room to delete or pin.

## Step 3: recognised parts

A clip that contains one of these shows it as a small button under its text. Tapping the button
pastes only that part. At most three buttons, in this order:

| part | recognised when |
|---|---|
| one-time code | 4 to 8 digits, or letters and digits together, **and** a word such as "kód", "code", "PIN" or "ověření" nearby |
| IBAN | known country, right length, and the check digits are correct |
| link | starts with `http://`, `https://` or `www.` |
| e-mail | a usual address |
| phone | starts with `+` or `00`, or nine digits in the Czech grouping |

- Without the nearby word a number is not a code, so years, prices and order numbers stay quiet.
- An IBAN is never also offered as a phone number or a code.
- Recognition runs on the phone, over text already in the history, when a row is shown. Nothing about
  it is stored or logged. No new permission, and no access to SMS.
- Long clips are read only up to the 1000 characters the row can show.

**Sensitive clips** never enter the history since T1, so neither the search nor the buttons can show
them. A test covers it.

## Where the code goes

- new `clipboard/`: `ClipFilter.kt` (matching), `ClipParts.kt` (recognition), `ClipSearchActivity.kt`
  (the window), `PickedClip.kt` (what to paste, and into which field)
- upstream, hooks only: a toolbar key, opening the window and pasting on return in `LatinIME`, one
  container in `clipboard_entry_key.xml`, the row adapter, and step 1 in `ClipboardDao`,
  `ClipboardHistoryManager` and `ClipboardHistoryRecyclerView`
- the new toolbar key is on by default in the clipboard toolbar. For an existing user new keys are
  added switched off, so a one-time migration turns this one on
- new texts in Czech, English and the four `en-r` variants

## Tests

Written first. Matching: case, diacritics, several words, no match. Parts: real and broken IBANs, a
code with and without its word, a year, a price, a link with a full stop after it. Storage: delete
and pin in a filtered list hit the right clip, a clip that is gone, "clear history" with a pinned
clip in the middle. Return: same field pastes, another field does not.

Then in the emulator, and last on the phone by hand.

## Not in this phase

Search inside images, Czech account numbers in the `123456789/0800` form, editing clips, and
encrypting the history.

## Decided by Olda

Approved as proposed: the search runs in a window above the keyboard, buttons for recognised parts are
only in the clipboard history, and the phase is two pull requests.

## Found while building

- Swiping a **pinned** clip sideways pastes it: the list ignores the swipe, so the row takes it for a
  tap. The original panel does the same, so it is left as it was.
- The incognito icon in the strip changes only at the next letter, in any field that asks for
  incognito. After closing the search it can therefore stay for a moment in an ordinary field.
- The buttons are only in the clipboard panel, as decided; the search window shows its rows without them.
- A mistyped IBAN is offered as nothing, and its digits are not offered as a code or a phone either.
- "Nearby" is 40 characters, and of several numbers the one nearest to the word wins. Codes written in
  groups, such as "123 456", are not recognised.
- A part that touches the 1000-character limit is left out, because the rest of it may lie behind it.
