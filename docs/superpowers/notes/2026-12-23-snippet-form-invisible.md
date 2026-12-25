# A snippet form that opened without being drawn

**2026-12-23.** Reported from the phone: a snippet that asks something "almost never works — it
just gets stuck and nothing happens, I have to tap elsewhere". Asked whether the form's row ever
appeared, the answer was the whole bug: *"it did, but only once I jumped to another text field —
otherwise it is stuck and does not react."*

## What was actually happening

Nothing was stuck. The form was open the entire time, doing exactly what it is built to do:
`InputLogic.onCodeInput` hands every keystroke to `SnippetFormController` while a form is open, and
only the keys in `SnippetFormKeys` pass through. What was missing was the form itself — nothing had
drawn it on the suggestion strip, so the keyboard looked dead while it quietly collected answers
nobody could see.

Tapping another field ends input, which starts input again, which calls
`LatinIME.onStartInputViewInternal` → `trySnippetSuggestion` — the first thing since the expansion
to paint the strip. That is why the form appeared only after "tapping elsewhere", and why the
keyboard came back to life: `onFinishInput` also drops the form.

## Root cause

`InputLogic.handleSeparatorEvent` paints the strip **before** it runs the expander:

```java
mSuggestionStripViewAccessor.setNeutralSuggestionStrip();   // ~line 1451
...
TextExpanderController.onSeparatorCommitted(...);           // ~line 1458, may open a form
```

By the time the form exists, the strip has already been painted for a world with no form in it,
and that keystroke asks for no further update (`setRequiresUpdateSuggestions` is set only on the
inline-emoji branch). So the form sat open and undrawn until something unrelated repainted the
strip.

Two sibling paths had the same shape, found by looking rather than by being reported:

| path | what it did | verdict |
|---|---|---|
| separator (`;zj` + space) | painted the strip, then opened the form | **broken** — never drawn |
| immediate (`;zj`, mode *as soon as it is typed*) | opens the form, then `setRequiresUpdateSuggestions` | drawn, but only when the posted update ran, ~0.5 s later |
| snippets panel (tap a row that asks something) | opens the form and returns early | **broken** — never drawn |

## Evidence

Driven over adb by tapping the real on-screen keys (`input text` bypasses the expander entirely and
proves nothing), in Chrome on an ordinary web field, `inputType=0xc0a1`:

- `qqx` → `Hotovo` with no placeholders expanded on space. Plain expansion was never broken.
- `qqz` → `Zjisteni c. {input:Cislo}: {cursor}` on space left `qqz ` in the field and painted
  nothing; every further key vanished.
- The same body on the immediate mode (`qqw`) drew `Cislo · Cancel · Done` on the strip as soon as
  the trigger was typed — the asymmetry that pinned the cause to `handleSeparatorEvent`.

The measurements had to work around two instrumentation suites (`cz.olda.tasks.debug.test`,
`cz.olda.doday.debug.test`) that were restarting and stealing focus throughout.

## The fix

One private helper in `InputLogic`, called at the three places where the expander can open a form:

```java
private void drawSnippetFormIfOpen() {
    if (SnippetFormController.isOpen()) {
        mSuggestionStripViewAccessor.setNeutralSuggestionStrip();
    }
}
```

`setNeutralSuggestionStrip()` is what the keyboard already calls to put something of its own on the
strip, and `trySnippetSuggestion` offers the form before anything else, so this draws it at once
rather than half a second later.

Three tests in `SnippetFormInputTest` assert the drawing, one per path, on the strip itself rather
than on `isOpen()` — a form nobody can see was the bug, and `isOpen()` was true the whole time.
