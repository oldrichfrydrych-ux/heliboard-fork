<!-- SPDX-License-Identifier: GPL-3.0-only -->
# Theme schedule, the boundary redraw, and two loose tokens (F10) — design

**Date:** 2026-12-20  **Size:** small change (short design; no builder check — the plan follows in
the same session and carries its own self-review)

## Intent

Assignment item F10, in full: *"Rozvrh a nedotažené tokeny. Režim „podle času" jde vybrat, ale časy
nastavit nejde: setSchedule v theming/ThemeSlots.kt:47–57 nemá volání mimo testy. Přidat volbu časů.
Podezření k ověření na telefonu: na přelomu rozvrhu se klávesnice nepřekreslí
(keyboard/KeyboardSwitcher.kt:209–220). Tokeny labelBold a borderWidthDp (theming/ThemeTokens.kt:28,
45) se ukládají, ale nic je nečte: navrhni, jestli je dopsat, nebo vyjmout."*

Three unfinished ends of the theming work, each small on its own: a mode that cannot be configured,
a redraw that does not happen, and two tokens that are stored and ignored.

## What is true today

- `ThemeSlots.setSchedule` has no caller outside `ThemeSlotsTest`. The four mode chips are in the
  theme editor (`theming/settings/ThemeEditorScreen.kt:253-265`), so **Schedule** can be selected,
  and it then silently uses the built-in 22:00–06:00. `schedule()` and `isNight()` are already
  right, midnight-crossing window included, and `currentMinuteOfDay()` is injectable.
- The suspected redraw failure is **confirmed in code**, not merely suspected. The reload condition
  in `KeyboardSwitcher.updateKeyboardThemeAndContextThemeWrapper` (209–220) has no term that changes
  at the boundary: the `KeyboardTheme` object is the style and does not depend on the slot, `uiMode`,
  dpi and orientation are unchanged, and `Colors.haveColorsChanged` is `false` for every colour set
  but `DynamicColors` (`latin/common/Colors.kt:53`). `LatinIME.loadSettings()` does re-resolve
  `mColors` on a new text field (`LatinIME.java:805-812`), so the slot does flip eventually — but
  the views are not rebuilt, so what the user sees is the old slot until the keyboard is built again.
- The two tokens are **not alike**. `labelBold` has a home: `KeyDrawParams.mTypeface` already exists
  and is already copied from `KeyVisualAttributes` (`keyboard/internal/KeyDrawParams.java:18,79`),
  and `KeyboardView` already reads a token two lines away (`mCenteredHints`, `KeyboardView.java:215`).
  `borderWidthDp` has none: a border needs a colour, and `ThemeTokens` deliberately holds no colour
  at all. Finishing it is not "read a token", it is opening colour in the token model.

## Goals

- The night window's two ends can be set from the theme editor, in the user's own time format.
- The editor says which slot that makes live right now, so a mis-set window is visible at once.
- The keyboard picks up the slot change at the schedule boundary rather than waiting for an
  unrelated reload trigger.
- `labelBold` reaches the keys, with a control and a preview.
- `borderWidthDp` is gone.

## Non-goals

- A live redraw while the keyboard sits open across the boundary. That needs an alarm or a tick in
  the keyboard's own process, and the difference it buys is seconds of a stale theme on a keyboard
  nobody is looking at.
- Bold labels in the emoji palette or the suggestion popup. Both keep their own `KeyDrawParams`
  (`EmojiPalettesView.java:364`, `MoreSuggestionsView.kt:91`); the token says key labels, and the
  main keyboard is where key labels are.
- Bold on the language name drawn over the spacebar. `MainKeyboardView.java:854` resolves that text
  against `Typeface.DEFAULT` and ignores `KeyDrawParams` entirely, so it would need a hook of its
  own in a second upstream file for one piece of overlay text that is not a key label.
- A border-width token in any form. It comes back when border colour does.
- Per-day schedules, sunrise/sunset, or a third slot.

## Anti-goals

What would make this a failure even if it worked:

- **A reload that fires every time.** The boundary check is on the keyboard's build path; a
  condition that is always true would rebuild the keyboard on every open.
- **A token that sticks.** `KeyDrawParams` is one long-lived object whose `updateParams` only
  overwrites `mTypeface` when the attributes carry one. Setting bold and never being able to unset
  it without restarting the keyboard would be worse than not having the switch.
- **A window that pins the keyboard to one slot for ever.** `isNight` already treats equal ends as
  selecting nothing, on purpose; the UI must not quietly "fix" that into selecting everything.
- **Losing a `.kbtheme`.** Removing a token must not stop an older file from importing.

## Constraints

- `java.time` is unavailable: core library desugaring is off and `minSdk` is 24, which is why
  `ThemeSlots` uses `Calendar`. Times are minutes since midnight, as they already are.
- `KeyboardSwitcher.kt` is the fork's **highest-risk upstream file** (22 hunks, CLAUDE.md), and
  `KeyboardView.java` the third (13). Both get hooks of one line, with the logic in `theming/`.
- Material3 is 1.5.0 (`app/build.gradle.kts:310`), so `TimeInput` is available; the project's own
  dialogs wrap `ThreeButtonAlertDialog`.
- New strings in `values/strings.xml` and `values-en-rGB`, `-rAU`, `-rCA`, `-rIN` only.
- `KbThemeFile`'s reader has `ignoreUnknownKeys = true` (`KbThemeFile.kt:50`), which is what makes
  removing a token safe for files already written.

## Approaches

**The boundary check — where the state lives**

| | how | why not |
|---|---|---|
| **A — the remembered slot lives in `ThemeSlots`** *(chosen)* | `ThemeSlots` keeps the slot the view was last built for; `KeyboardSwitcher` gains one term in its condition and one call in its reload block | — |
| B — a `currentIsNight` field in `KeyboardSwitcher`, beside `currentUiMode` | the state sits with its siblings | the decision is then only reachable through an IME and a view hierarchy, so the bug gets no test — and the assignment requires one. It also puts fork logic in the fork's riskiest upstream file |
| C — an alarm or a handler at the boundary | redraws live | a timer in the keyboard's process, for a keyboard nobody is looking at |

A costs one thing: the remembered flag sits away from `currentUiMode`, `currentOrientation` and
`currentDpi`, which are the same kind of state. It is read and written on the UI thread only, as
those are.

**The time control**

| | how | why not |
|---|---|---|
| **A — Material3 `TimeInput` in `ThreeButtonAlertDialog`** *(chosen)* | the project's own dialog frame, two entries, keyboard entry rather than a clock face | — |
| B — the platform `TimePickerDialog` | free 12/24-hour handling | a second visual language in the middle of a Compose settings screen |
| C — two sliders, as the token sliders already are | no new dialog at all | a slider is a poor way to say 22:00, and the screen already has six of them |

## The design

**Times.** Two rows under the mode chips, shown only while **Schedule** is the selected mode:
*From* and *To*, each showing its time through `android.text.format.DateFormat.getTimeFormat(ctx)`
so a device on 12-hour time says `10:00 PM`. Tapping one opens a dialog holding Material3
`TimeInput`, seeded from the stored minute, and writes back through `setSchedule`. Under them one
line of plain text saying what the window makes live now — *Night theme is active now* or *Day theme
is active now* — and, when the two ends are equal, a line saying the schedule selects nothing and
the day theme stays. Saving a time calls `KeyboardSwitcher.setThemeNeedsReload()`, as the mode chips
already do.

**The boundary.** `ThemeSlots` gains two functions: one answering whether the live slot differs from
the one the keyboard view was built for, and one recording the slot at build time. Both take an
injectable `nowMinutes`, as `isNight` does, so the boundary is testable without waiting for 22:00.
`KeyboardSwitcher.updateKeyboardThemeAndContextThemeWrapper` gains one term in its condition and one
call inside the block that already resets `themeNeedsReload` and the three `current*` fields.

**`labelBold`.** `ThemeResolver.labelBold(context): Boolean?` — nullable, unlike `labelScale`, which
takes a built-in default. Null means the theme does not set it and nothing is touched, which is
upstream's behaviour exactly. `KeyboardView` applies it beside `mCenteredHints`, deriving from the
typeface `updateParams` just left in place rather than replacing it:
`Typeface.create(current, BOLD or NORMAL)`. That is what makes the switch reversible — turning it off
asks for the normal weight of the same family instead of leaving the bold one behind — and what keeps
a theme's own typeface from being thrown away. A switch in the editor next to *Centred hints*, and
the same weight in `ThemePreview`.

**`borderWidthDp`.** Out of `ShapeTokens`, out of `KbThemeFile`'s `Shape` and its two mappings, and
out of the sentence in `ThemeDrawables`' KDoc that refers to it. A `.kbtheme` carrying it still
imports; the value is ignored, as it already is.

## Left to the builder

- The exact wording of the six new strings, within the string rules.
- Whether the time dialog is one file or two (one per end) — it is the same dialog twice.
- Where the "active now" line sits relative to the two rows.

## Verification

`ThemeSlots`' boundary functions and `ThemeResolver.labelBold` are plain Kotlin over preferences and
are unit-tested, the boundary with an injected clock, so the redraw bug has a test that fails
without the fix. The `.kbtheme` import of a file still carrying `borderWidthDp` is tested too. What
needs the phone: the two dialogs, the time format, the bold labels on real keys, and — the point of
the exercise — setting the window a minute ahead, watching the keyboard pick the other slot up at
the next open, and confirming it does **not** rebuild on every open afterwards.
