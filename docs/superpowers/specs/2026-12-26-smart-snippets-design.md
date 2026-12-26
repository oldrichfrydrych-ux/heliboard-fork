# Smarter snippets (T7): design

**Status: approved by Olda on 2026-12-26, all three proposals included.** The notation below is the part that is
hard to change later.

## Intent

Less filling in, and snippets that fit the situation: a form that starts with the likely answer, one
choice that changes several places, a sum worked out from what was typed, and snippets that keep to
the apps they were written for.

## What reading the code added

1. `{input:…}` takes everything up to the brace as its label, so `{input:Město=Praha}` already means
   a field labelled "Město=Praha". Putting the default there would change existing snippets.
2. `{date+7d:yyyy}` already has a pattern to follow: **what stands before the colon adjusts the
   placeholder**. Everything new goes there. `{input=…:`, `{input last:` and `{choice name:` are
   plain text today, so no working placeholder changes its meaning.
3. Form fields are read by a hand-written scan, not a regular expression, because Android and the
   test machine disagree about braces and digits. The new notation extends that scan.
4. Files in the app's own folder reach a backup only if a list names them, and preferences always do.
   So remembered values go to a file, never to preferences.

## The notation

| write | what it does |
|---|---|
| `{input:Město}` | as today |
| `{input=Praha:Město}` | the field starts filled with "Praha" |
| `{input last:Město}` | starts with the value used last time in this snippet |
| `{input last=Praha:Město}` | the last value, or "Praha" the first time |
| `{choice:pan\|paní}` | as today: each one asks for itself |
| `{choice osoba:pan\|paní}` | every choice named "osoba" follows one answer |
| `{calc:Počet*Cena}` | a sum with the numbers from the fields "Počet" and "Cena" |
| `{calc 2:Počet*Cena}` | the same with exactly two decimal places |

### Default and last value

- With a default, the label is what follows the **last** colon, so `{input=8:00:Čas}` starts with
  "8:00". The colon is always needed; `{input=Praha:}` is a field without a label.
- A default is plain text. It cannot contain `}` or another placeholder.
- The filled-in value behaves as if selected: the first letter replaces it and backspace clears it.
  A tap on it keeps it for editing. Done accepts it as it is. The form opens even when every field
  is filled in, so nothing is inserted unseen.
- Only `{input}` has a default or a last value, not `{choice}`.

### Linked choices

`Vážen{choice osoba:ý|á} {choice osoba:pane|paní} {input:Příjmení}` asks once. The answer is a
position: the second option here is the second option everywhere. The buttons show all the forms
together, "ý · pane" and "á · paní", so an ending alone is never the only thing to go by.

The name is letters and digits, upper or lower case alike. All choices with one name need the same
number of options; if they differ, none of them is asked and they stay in the text as written, so the
mistake is visible. Nothing is declined automatically.

### Sums

- `+ - * /` and brackets, numbers written in the snippet (`{calc:Cena*1,21}`), and fields by label.
  No functions, conditions or variables.
- A label used in a sum consists of letters, digits and spaces and starts with a letter,
  upper or lower case alike. If two fields share a label, the first one counts.
- Numbers may use a decimal comma or point, and spaces between thousands.
- The result has a **decimal comma**, at most two decimal places and no trailing zeros. A digit from
  0 to 6 before the colon fixes the number of places. Halves round away from zero. Calculated in decimal, so
  0,1 + 0,2 is 0,3.
- If a field used in a sum does not hold a number, Done goes back to it and says that a number is
  needed. An unknown label, a division by zero or a broken sum leaves the placeholder as written.

### In general

- Order inside the text does not matter: a sum may stand before the fields it uses.
- As with `{input}` today, the new notation works in the snippet itself, not in one nested through
  `{snippet:…}`.
- A mistyped placeholder stays in the text as written, as today.

## Snippets for chosen apps

Not a placeholder but a setting of the snippet: **Only in these apps**, picked from the installed
ones; none picked means everywhere, as today. In other apps such a snippet does not expand, does not
offer its chip and is not in the panel. Used through `{snippet:…}` in another snippet, it works
everywhere, because there it is a building block.

One trigger still belongs to one snippet. The same trigger with a different text in each app is not
part of this.

## Privacy

- Values are remembered only where the snippet says `last`, one per field, and only after Done
  has inserted the text. An answer over 200 characters is not remembered, and an emptied field
  forgets what it held.
- Nothing is remembered in incognito mode or in a field that asks apps not to learn. On a locked
  screen nothing is remembered or filled in from memory.
- They live in a file of their own, `snippet-last-values.json`. It is in neither Android's backup nor
  the automatic one, nor in the manual backup or the snippet export. A test pins that.
- Deleted from the text expander's menu, **Forget the last values**, and with the snippet itself.
  Renaming the trigger keeps them.
- No new permission, nothing in the log.

## Export

`SnippetFile` goes to version 2, because an older build would silently drop the app limit. Version 1
and a bare list are read as before. An older build refuses a version 2 file with the message it
already has.

## Where the code goes

- `expander/form/SnippetFormParser.kt`, `SnippetForm.kt`, `SnippetFormView.kt`: extended
- new `expander/form/SnippetSum.kt` (the sums), `expander/form/LastValues.kt` (the file),
  `expander/SnippetApps.kt` (the app limit)
- `Snippet.kt` gets one field with an empty default, so stored snippets read as they are
- the editor gets the app picker, help for the new notation and a warning, not a block, when a sum
  names an unknown field, cannot be read, or when linked choices differ in length
- upstream files: at most passing on which app is being typed in

## Two pull requests

The phase is large, so it is split; each part is usable alone.

1. Snippets for chosen apps, and export version 2.
2. The new notation: default and last value, linked choices, sums.

## Tests

Written first. Every existing expander test passes unchanged. Each line of the notation table;
malformed and unclosed forms of each stay as written; labels with `=`, `|` and spaces in today's
`{input:…}` keep their meaning. Digits outside 0-9 are not numbers, and the new code holds no regular
expression, both because Android would differ from the test machine. Sums: precedence, brackets,
decimal comma and point, thousands, rounding, division by zero, not a number. Last value: kept after
Done, not after Cancel, not in incognito, not when locked, renamed, deleted, absent from every backup
list. Apps: typing, chip, panel, nested, unknown app. Files: version 1, bare list, version 2, newer.

Then in the emulator, and last on the phone by hand.

## Not in this phase

Automatic declension, scripting, defaults for choices, sums with dates, new notation in nested
snippets, and one trigger with several texts.

## To decide

1. **The notation as in the table.**
2. **A decimal comma in results, always (proposed)**, or the phone's own format. The phone is set to
   English with the Czech region, where the format depends on the Android version.
3. **Last values kept per snippet (proposed)**, or shared by every snippet with the same label.
