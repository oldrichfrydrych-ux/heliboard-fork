# Form inside a snippet (F7) — design

Design, 2026-12-19. Assignment item F7.

> Zástupné znaky `{input:Popisek}` a `{choice:a|b|c}`, které `expander/Placeholders.kt:72–73`
> uvádí jako nehotové. Při rozbalení klávesnice ukáže ve své ploše krátký formulář; po vyplnění
> vloží text, po zrušení nevloží nic a zkratka zůstane.
>
> Otevřené a nejtěžší: kam jde psaný text, když klávesnice píše do vlastního pole. Podívej se, jak
> to řeší hledání emoji.

## The finding that decides this

The assignment points at emoji search for the answer. Emoji search does not have one, and neither
does the snippets panel. **Nothing in this keyboard owns an editable text field today.**

| what | how it takes text | where that leaves F7 |
|---|---|---|
| `EmojiSearchActivity.kt` | a real `Activity` with a real `EditText`, outside the keyboard window | works, because the focus belongs to an activity — but it is a separate screen, not "ve své ploše" |
| inline emoji search | types the query **into the target app's own field** behind a `:` marker (`InputLogic.java:94`, `:1677`), ended by `KeyCode.INLINE_EMOJI_SEARCH_DONE` (`:880`) | no own field needed, but the user's document carries the query while it is typed |
| snippets panel | `TextExpanderController.panelQuery(mConnection)` (`InputLogic.java:1216`) reads **what is already typed in the real field** | it filters, it does not accept input |

The reason is structural, not an oversight: an IME window is `FLAG_NOT_FOCUSABLE`, so a `View` it
hosts cannot hold input focus and an `EditText` inside the keyboard would not receive key events.
Panels in this keyboard send events outward — `SnippetsPanelView.kt:206` calls
`actionListener?.onCodeInput(...)` — and nothing routes events inward.

So F7 cannot "add a text field to the panel". It has to choose where the characters go.

## Three ways to take the text

### A. Type into the target field, strip it afterwards

Follow inline emoji search: let the characters land in the user's document, keep track of the range,
remove it when the form is confirmed or cancelled.

- **For:** precedent in this repo; the text is visibly editable with the ordinary keyboard, caret,
  autocorrect and backspace, for free.
- **Against:** the user's document holds `Zjištění č. ` plus a half-typed number for as long as the
  form is open. In a chat app an accidental send transmits it. Recovery after a focus change, an app
  that rewrites the field, or a crash leaves debris in someone's real text. For a *search* box,
  where the worst case is a stray `:smile`, that trade is fine. For filling in a form whose whole
  point is to compose text before it is inserted, it inverts the feature.

### B. A separate activity, like `EmojiSearchActivity`

- **For:** a real field, no focus tricks, no debris.
- **Against:** the assignment says the keyboard shows the form **in its own area**. Launching a
  full-screen activity over the app the user is typing in, for one fill-in field, is a different
  feature. It also cannot work while the keyboard is in a password field in some apps.

### C. A local buffer, drawn by the form, fed by intercepted key events — **recommended**

The form keeps its own `String`. While it is open, `onCodeInput` hands letters, digits, space and
backspace to the form instead of to `InputLogic`'s normal path, and the form draws the text itself
(a `TextView`, not an `EditText`). The target field is not touched until the form is confirmed.

- **For:** nothing reaches the user's document until they confirm, which is the behaviour the
  assignment asks for ("po zrušení nevloží nic"). No focus problem, because no view needs focus. The
  main keyboard stays visible and usable, which a panel replacing it would not allow.
- **Against:** it is a second, thinner input path. Autocorrect, suggestions, gesture typing and the
  clipboard do not apply inside the form unless each is wired in, and that is deliberate: a label and
  a number do not want autocorrect. A composing region left behind by the abbreviation must be
  finished before the form opens, or the two edits race.

## What gets built

New files, all under `expander/form/`:

- `SnippetForm.kt` — the state: the fields parsed out of the template, which one is active, the text
  typed so far, and whether the form is confirmed or cancelled. No Android types, so it is testable
  on the JVM.
- `SnippetFormParser.kt` — turns a template into an ordered list of fields. `{input:Label}` gives a
  free-text field; `{choice:a|b|c}` gives a pick list. Parsing stays separate from
  `Placeholders.kt`, which keeps resolving the placeholders it already knows.
- `SnippetFormView.kt` — the strip drawn above the keyboard: the label, the text so far, the choices
  as chips, and Cancel / Next / Done.
- `SnippetFormController.kt` — the one object `LatinIME` talks to: "is a form open", "here is a key
  event", "here is the finished text".

Upstream files take **one hook**: an early return in `InputLogic.onCodeInput` that offers the event
to `SnippetFormController` first. Everything else lives in `expander/form/`.

## Open questions, answered

**Where does the typed text go?** Into the form's own buffer (option C). The target field is
untouched until Done.

**What happens to the abbreviation while the form is open?** It stays. The expansion is applied
only on Done, as one edit, by the path `applyExpansion` already uses, so a single backspace reverts
it exactly as it reverts any other expansion. On Cancel nothing is deleted and nothing is inserted —
the abbreviation is left as the user typed it, which is what the assignment asks for.

**What if the app takes focus away, or the keyboard closes, with a form open?** The form is dropped
and nothing is inserted. The abbreviation stays. This is the same answer as Cancel, and it is the
only safe one: a form restored into a different field would insert text where it was never asked for.

**Does the form see gesture typing?** No. A swipe while a form is open is ignored rather than routed,
because the decoder returns whole words against the dictionaries and a `{input:Číslo}` wants digits.
Worth revisiting once there is a reason to.

**`{choice:}` with one option, or an empty one (`{choice:a||c}`)?** One option is not a question: it
resolves straight to that value with no form. An empty alternative is a legal choice meaning "leave
this out" and shows as an empty chip.

**Nested forms (`{snippet:abbr}` whose target has its own `{input:}`)?** The nested snippet's fields
join the outer form's list, in the order the resolver reaches them, under the existing recursion
budget. If that proves confusing in use it becomes a restriction, not a redesign.

## Tests, red first

On the JVM, no Robolectric:

- the parser: `{input:Label}`, `{choice:a|b|c}`, both in one template, one with an empty alternative,
  a single-option choice, an unclosed `{input:` left as written, and a template with neither.
- the state: typing, backspace past the start, moving between fields, confirm, cancel.
- the existing `resolvePlaceholders` tests must pass unchanged — a template with no form placeholder
  is resolved exactly as today.

With Robolectric: a form open, a key event arriving, and the target field still empty afterwards.
That is the assertion the whole design rests on.

## On the phone

`;zj` from the assignment's own example table expands to `Zjištění č. {input:Číslo}: {cursor}`. Type
it, fill the number, confirm, and check the text lands with the cursor after the colon. Then type it
again and cancel: nothing inserted, `;zj` still there. Then open a form and switch apps: nothing
inserted, no debris in either field.

## Not in this item

Editing a snippet's form fields in the settings screen, a default value per field, and remembering
the last value used. None is needed to make `{input:}` and `{choice:}` work, and each is a feature of
its own.
