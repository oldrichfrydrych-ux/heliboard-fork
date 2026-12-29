# Task and Event on a long press of Enter — design

**Status: decided with Olda in conversation on 2026-12-29.** Builds on
[T8](2026-12-26-text-edits-design.md).

## Intent

Write a line anywhere and turn it into a task or an event at once. T8 can do that, but it takes the
toolbar, the Edit text key and a selection first, which is too slow for a quick note.

## What it does

A long press of Enter offers **Task** and **Event** where it offered the clipboard and the emoji.
Olda reaches those two from elsewhere.

| in the field | what is sent |
|---|---|
| a selection | the selection |
| nothing selected | the whole text of the field |
| no text, or a password field | nothing: an empty form opens |

- Task is right above the finger, so holding and letting go is enough. Event is one slide away.
- The app opens its own form with the text filled in. Nothing is saved until Olda confirms it there,
  and the text stays in the field.
- An app that is not installed is not offered. With neither installed, Enter keeps what upstream
  gives it. The offer is made when the keyboard is drawn, so an app installed since then may show up
  only after the keyboard restarts.
- In a password field Enter offers neither, and the clipboard is gone from there too.
- The keys to the previous and the next field stay, left of the two, so that Task is above the finger
  in every field.
- The buttons in the Edit text row stay as they are: a hold cannot be seen, they can.

A text over 100 000 characters is not sent, and a short message says so.

## Approaches

1. **Two keys pinned beside the suggestions.** One tap, but they take room from the suggestions.
2. **A long press of Enter.** Olda's idea, and his choice. Costs no room, but has to be known.
3. **An offer when the text looks like a date.** The keyboard would have to understand dates, and the
   offer would come and go.

Saving without the form was left out: it needs changes in both apps, and a date read wrongly would
go unnoticed.

## Things to know

- **Lente opens nothing on an empty share**, so its empty form is asked for by the extra its own
  widget uses, `cz.olda.doday.extra.OPEN_EDITOR`. It goes on Lente's own launch intent: from
  Android 13 on, a call from another app that matches no filter of the activity is not delivered.
- **Iter puts the whole text into the name of the task**, Lente the first line into the name and all
  of it into the notes. That is each app's own rule.

## Where the code goes

- new `textedit/EnterSendKeys.kt`: the popup keys, reading the field, opening the app
- `textedit/SendTo.kt`: the empty form
- upstream, hooks only: two codes in `KeyCode`, one call in `TextKeyData`, one case in `InputLogic`
