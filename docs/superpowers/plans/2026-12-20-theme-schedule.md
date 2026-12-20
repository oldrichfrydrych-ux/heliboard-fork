<!-- SPDX-License-Identifier: GPL-3.0-only -->
# Theme schedule, the boundary redraw, and two loose tokens (F10) — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Make the by-time theme mode usable — its two ends settable, the slot it selects visible,
and the keyboard picking the change up at the boundary — then finish `labelBold` and drop
`borderWidthDp`.

**Architecture:** Four contained pieces. The boundary decision becomes a pure function in
`ThemeSlots` with the remembered slot held by `KeyboardSwitcher` beside its three sibling fields,
so the upstream hook is three lines and the decision is unit-tested. The times get two rows and a
dialog in the fork's own theme editor. `labelBold` follows the path `labelScale` and `hintCentered`
already took: a `ThemeResolver` accessor read where the value is consumed. `borderWidthDp` comes out
of the schema.

**Tech Stack:** Kotlin, Compose Material3 1.5.0 (`TimeInput`), `kotlin.test` with Robolectric,
`android.text.format.DateFormat` for the user's own time format. No new dependency.

**Spec:** `docs/superpowers/specs/2026-12-20-theme-schedule-design.md`

## Global Constraints

- `java.time` is unavailable (desugaring off, `minSdk 24`). Times are minutes since midnight and
  `Calendar` is the clock, as `ThemeSlots` already has it.
- **Logic does not go into upstream files.** `KeyboardSwitcher.kt` is the fork's riskiest at 22
  hunks and `KeyboardView.java` its third at 13; each gets hooks only, the logic living in
  `theming/`.
- New strings go to `values/strings.xml` **and** `values-en-rGB`, `-rAU`, `-rCA`, `-rIN`, as
  CLAUDE.md requires. No Czech, no other locale, nothing in `fastlane/`.
- GPL-3.0 headers on new files.
- `./gradlew assembleDebug` and `./gradlew testRunTestsUnitTest -PtestBuildType=runTests
  -PskipNetworkTests` must both pass at the end of every task; the suite is 96 classes with zero
  failures before this plan starts.
- No timer, alarm or tick in the keyboard's process.

## Review Focus

Inputs the spec implies and an obvious reading would get wrong. Each is pinned by a test in the task
that owns the code.

1. **Nothing has moved** — the boundary check must answer *no change*. A condition that is always
   true rebuilds the keyboard on every single open, which is the spec's first anti-goal. (Task 1)
2. **The settings screen's live preview** — `SettingsActivity.forceNight` wins inside `isNight`, so
   a keyboard built while the preview forced the other slot must count as changed once the preview
   is gone, or the keyboard keeps the previewed slot. (Task 1)
3. **The boundary minute itself** — `isNight` is `>= from` and `< to`, so 22:00 is already night and
   06:00 is already day. The check must agree with that, not with a reading one minute off. (Task 1)
4. **`labelBold` turned back off** — the typeface must return to the normal weight without
   restarting the keyboard. `KeyDrawParams` is one long-lived object whose `updateParams` only
   overwrites `mTypeface` when the attributes carry one, so a token that cannot be unset is the
   spec's "a token that sticks" anti-goal. (Task 3)
5. **A `.kbtheme` still carrying `borderWidthDp`** — it must import, with its other tokens intact.
   (Task 4)

---

### Task 1: The boundary redraw

**Files:**
- Modify: `app/src/main/java/helium314/keyboard/theming/ThemeSlots.kt`
- Modify: `app/src/main/java/helium314/keyboard/keyboard/KeyboardSwitcher.kt` (upstream — three lines)
- Test: `app/src/test/java/helium314/keyboard/theming/ThemeSlotsTest.kt` (add to the existing class)

**Interfaces:**
- Produces: `fun slotChanged(builtForNight: Boolean?, context: Context, nowMinutes: Int = currentMinuteOfDay()): Boolean`
  on `ThemeSlots` — true when the live slot differs from the one the view was built for. A null
  `builtForNight` means nothing has been built yet and always counts as changed.

**Deviation from the spec, and why.** The design doc has `ThemeSlots` *hold* the remembered slot. It
does not: the function is pure and `KeyboardSwitcher` holds the value in a field beside
`currentUiMode`, `currentOrientation` and `currentDpi`. A remembered value inside an `object` would
be static mutable state that Robolectric carries between test methods, so the tests would need a
`resetForTest` hook in production code to be isolated at all — and the doc's own stated cost, that
the flag sits away from its siblings, disappears. The cost is one more line in the upstream file
(three rather than two).

- [ ] **Step 1: Write the failing tests**

With `mode = SCHEDULE` and the default 22:00–06:00 window unless a row says otherwise. `night` and
`day` below stand for the slot a build happened in: pass `true` or `false` as `builtForNight`.

| test name | call | expected |
|---|---|---|
| `nothing moved is not a slot change` *(Review Focus 1)* | `slotChanged(false, ctx, 21 * 60 + 30)` | `false` |
| `crossing into the night window is a slot change` | `slotChanged(false, ctx, 22 * 60 + 30)` | `true` |
| `the opening minute is already night` *(Review Focus 3)* | `slotChanged(false, ctx, 22 * 60)` | `true` |
| `the closing minute is already day` *(Review Focus 3)* | `slotChanged(true, ctx, 6 * 60)` | `true` |
| `a build inside the window is not a change while it lasts` | `slotChanged(true, ctx, 23 * 60)` | `false` |
| `nothing built yet is always a change` | `slotChanged(null, ctx, 12 * 60)` | `true` |
| `a window set to a single minute changes twice a day` | `setSchedule(ctx, 9 * 60, 9 * 60 + 1)`; `slotChanged(false, ctx, 9 * 60)` | `true` |
| `the settings preview leaving is a slot change` *(Review Focus 2)* | `SettingsActivity.forceNight = true`; `slotChanged(false, ctx, 12 * 60)` is `true`; then `forceNight = null`; `slotChanged(true, ctx, 12 * 60)` is `true` | both `true` |
| `always light never reports a change` | `setMode(ALWAYS_LIGHT)`; `slotChanged(false, ctx, 23 * 60)` | `false` |

The preview row restores `SettingsActivity.forceNight = null` at its end; the existing
`clearModeState()` does not reset it.

- [ ] **Step 2: Run them and verify they fail**

Run: `./gradlew testRunTestsUnitTest -PtestBuildType=runTests -PskipNetworkTests --tests "*ThemeSlotsTest*"`
Expected: FAIL with "Unresolved reference 'slotChanged'".

- [ ] **Step 3: Implement `slotChanged`**

One line of body — `builtForNight != isNight(context, nowMinutes)` — and a KDoc saying what it is
for, that a null means nothing is built, and that the caller records the value it was given.

- [ ] **Step 4: Run them and verify they pass**

Run: the command from Step 2. Expected: PASS, the class's existing tests plus 9, 0 failures.

- [ ] **Step 5: Hook it into `KeyboardSwitcher`**

Three lines in `updateKeyboardThemeAndContextThemeWrapper` (`KeyboardSwitcher.kt:203-230`): a
`private var builtForNight: Boolean? = null` beside `currentDpi`, a
`|| ThemeSlots.slotChanged(builtForNight, context)` term in the condition, and
`builtForNight = ThemeSlots.isNight(context)` inside the block that already resets `themeNeedsReload`
and the three `current*` fields. A comment on the term saying what it is for — nothing else in that
condition notices the schedule, because the style object, the ui mode, the dpi and the orientation
are all unchanged at the boundary and `Colors.haveColorsChanged` is false for every colour set but
Material You.

- [ ] **Step 6: Build**

Run: `./gradlew assembleDebug`
Expected: BUILD SUCCESSFUL.

- [ ] **Step 7: Commit**

```bash
git add app/src/main/java/helium314/keyboard/theming/ThemeSlots.kt \
        app/src/main/java/helium314/keyboard/keyboard/KeyboardSwitcher.kt \
        app/src/test/java/helium314/keyboard/theming/ThemeSlotsTest.kt
git commit -m "theming: rebuild the keyboard when the schedule crosses its boundary"
```

---

### Task 2: Setting the two ends

**Files:**
- Create: `app/src/main/java/helium314/keyboard/theming/settings/TimeOfDayDialog.kt`
- Modify: `app/src/main/java/helium314/keyboard/theming/settings/ThemeEditorScreen.kt`
- Modify: `app/src/main/res/values/strings.xml` and `values-en-rGB`, `-rAU`, `-rCA`, `-rIN`

**Interfaces:**
- Consumes: `ThemeSlots.schedule`, `setSchedule`, `mode`, `isNight`; `ThreeButtonAlertDialog`.
- Produces:
  ```kotlin
  @Composable fun TimeOfDayDialog(
      title: String,
      initialMinutes: Int,
      onDismissRequest: () -> Unit,
      onDone: (Int) -> Unit,
  )
  ```
  Minutes since midnight in, minutes since midnight out, so the caller never handles hours.

- [ ] **Step 1: Add the strings, in the five English files only**

| key | value |
|---|---|
| `theming_schedule_from` | `Night theme from` |
| `theming_schedule_to` | `Night theme until` |
| `theming_schedule_active_night` | `The night theme is active now.` |
| `theming_schedule_active_day` | `The day theme is active now.` |
| `theming_schedule_empty` | `Both times are the same, so the night theme is never selected.` |

And one **change**, in `values/strings.xml` where it lives: `theming_mode_schedule` is
`Schedule (22:00–06:00)` and must become `Schedule`. The chip cannot keep naming one window once
the window is settable, and the two rows below it say the times anyway.

- [ ] **Step 2: Write `TimeOfDayDialog`**

`rememberTimePickerState(initialHour = initialMinutes / 60, initialMinute = initialMinutes % 60,
is24Hour = DateFormat.is24HourFormat(ctx))`, a `TimeInput` for the content of a
`ThreeButtonAlertDialog`, and `onDone(state.hour * 60 + state.minute)` on confirm.
`@OptIn(ExperimentalMaterial3Api::class)`, as `DateRangePickerModal.kt` and `SettingsActivity.kt`
already do. `TimeInput`, not `TimePicker`: the clock face wants far more height than this dialog has,
and a time is quicker typed than dialled.

- [ ] **Step 3: Add the two rows and the active-slot line**

In `ThemeEditorScreen`, after the mode chips (`:253-265`) and **only while
`ThemeSlots.mode(ctx) == SCHEDULE`**: two rows in the shape of `TokenSwitch`'s own
(`Modifier.padding(horizontal = 12.dp, vertical = 4.dp)`, label at `weight(1f)`), each showing its
time through `DateFormat.getTimeFormat(ctx).format(...)` on a `Calendar` set to that hour and minute,
each opening `TimeOfDayDialog`. Saving writes through `ThemeSlots.setSchedule`, calls
`KeyboardSwitcher.getInstance().setThemeNeedsReload()` as the chips do, and bumps `refreshKey`.

Below them one line of `bodySmall`: `theming_schedule_active_night` or `_day` from
`ThemeSlots.isNight(ctx)`, replaced by `theming_schedule_empty` when the two ends are equal. It is
read at composition and after each save, so it does not tick over on its own while the screen sits
open — the one place that matters is right after setting a time, and there it is correct.

- [ ] **Step 4: Build**

Run: `./gradlew assembleDebug`
Expected: BUILD SUCCESSFUL.

- [ ] **Step 5: Check the strings landed in all five English files**

Run: `for f in app/src/main/res/values/strings.xml app/src/main/res/values-en-r{GB,AU,CA,IN}/strings.xml; do echo "$f $(grep -c 'name="theming_schedule_' $f)"; done`
Expected: `5` for each of the five.

- [ ] **Step 6: Commit**

```bash
git add app/src/main/java/helium314/keyboard/theming/settings/TimeOfDayDialog.kt \
        app/src/main/java/helium314/keyboard/theming/settings/ThemeEditorScreen.kt \
        app/src/main/res/values/strings.xml app/src/main/res/values-en-rGB/strings.xml \
        app/src/main/res/values-en-rAU/strings.xml app/src/main/res/values-en-rCA/strings.xml \
        app/src/main/res/values-en-rIN/strings.xml
git commit -m "theming: set the night window's two ends from the theme editor"
```

No test of its own: Compose, and the module has no Compose test dependencies
(`app/build.gradle.kts:319-329`). Every rule it applies is `ThemeSlots`', and that is tested.

---

### Task 3: `labelBold` reaches the keys

**Files:**
- Modify: `app/src/main/java/helium314/keyboard/theming/ThemeResolver.kt`
- Modify: `app/src/main/java/helium314/keyboard/keyboard/KeyboardView.java` (upstream — one line)
- Modify: `app/src/main/java/helium314/keyboard/theming/settings/ThemeEditorScreen.kt`
- Modify: `app/src/main/java/helium314/keyboard/theming/settings/ThemePreview.kt`
- Modify: `app/src/main/java/helium314/keyboard/theming/ThemeTokens.kt` (its KDoc says nothing reads it)
- Modify: the five English `strings.xml`
- Test: `app/src/test/java/helium314/keyboard/theming/ThemeResolverTest.kt`

**Interfaces:**
- Produces, on `ThemeResolver`:
  - `fun labelBold(context: Context): Boolean?` — nullable, unlike `labelScale(context, builtIn)`:
    null means the theme does not set it and the caller touches nothing, which is upstream's
    behaviour exactly.
  - `fun labelTypeface(current: Typeface, bold: Boolean?): Typeface` — pure, so the reversibility
    Review Focus 4 asks about has a test. `null` hands `current` back untouched; otherwise
    `Typeface.create(current, BOLD or NORMAL)`, which derives from whatever typeface is in place
    rather than replacing it.

- [ ] **Step 1: Write the failing tests**

| test name | body | expected |
|---|---|---|
| `labelBold is null when no theme is active` | no stored theme | `null` |
| `labelBold reads the active theme's token` | store a theme with `labelBold = true` | `true` |
| `labelBold reads a token set to false` | store a theme with `labelBold = false` | `false` |
| `a null token leaves the typeface alone` | `labelTypeface(Typeface.MONOSPACE, null)` | the same instance |
| `the token turned off returns the normal weight` *(Review Focus 4)* | `labelTypeface(Typeface.DEFAULT_BOLD, false).style` | `Typeface.NORMAL` |
| `the token turned on returns the bold weight` | `labelTypeface(Typeface.DEFAULT, true).style` | `Typeface.BOLD` |

Follow `ThemeResolverTest`'s existing way of putting a theme in the store. If Robolectric's `Typeface`
shadow cannot answer `style` for a derived typeface, drop the last two rows, ledger it as a ruling,
and say in the final report that reversibility was checked on the phone only.

- [ ] **Step 2: Run them and verify they fail**

Run: `./gradlew testRunTestsUnitTest -PtestBuildType=runTests -PskipNetworkTests --tests "*ThemeResolverTest*"`
Expected: FAIL with "Unresolved reference 'labelBold'".

- [ ] **Step 3: Implement both functions**

Beside `labelScale` and `hintCentered`, in the same shape.

- [ ] **Step 4: Run them and verify they pass**

Run: the command from Step 2. Expected: PASS, the class's existing tests plus up to 6, 0 failures.

- [ ] **Step 5: Hook it into `KeyboardView`**

One line in `setKeyboard`, next to `mCenteredHints` (`KeyboardView.java:215`) and after the two
`mKeyDrawParams.updateParams` calls, since it derives from what they leave behind:
`mKeyDrawParams.mTypeface = ThemeResolver.INSTANCE.labelTypeface(mKeyDrawParams.mTypeface,
ThemeResolver.INSTANCE.labelBold(getContext()));`

- [ ] **Step 6: Add the control and the preview**

Replace the "No 'Bold labels' control" comment in `ThemeEditorScreen` (`:221-223`) with a
`TokenSwitch` beside *Centre hints*, `checked = theme.typography.labelBold == true`, writing
`labelBold = it`. In `ThemePreview`, give the key label
`fontWeight = if (theme.typography.labelBold == true) FontWeight.Bold else FontWeight.Normal`.
Strings: `theming_label_bold` = `Bold key labels`, `theming_label_bold_note` = `Draws key labels in
the bold weight of the same typeface.` Correct `TypographyTokens`' KDoc, which still says nothing
reads `labelBold` and that there is no control for it.

- [ ] **Step 7: Build, check the strings, run the whole suite**

Run: `./gradlew assembleDebug testRunTestsUnitTest -PtestBuildType=runTests -PskipNetworkTests`
Expected: BUILD SUCCESSFUL; every class `failures="0" errors="0"`.

Run: `for f in app/src/main/res/values/strings.xml app/src/main/res/values-en-r{GB,AU,CA,IN}/strings.xml; do echo "$f $(grep -c 'name="theming_label_bold' $f)"; done`
Expected: `2` for each of the five.

- [ ] **Step 8: Commit**

```bash
git add app/src/main/java/helium314/keyboard/theming/ThemeResolver.kt \
        app/src/main/java/helium314/keyboard/theming/ThemeTokens.kt \
        app/src/main/java/helium314/keyboard/keyboard/KeyboardView.java \
        app/src/main/java/helium314/keyboard/theming/settings/ThemeEditorScreen.kt \
        app/src/main/java/helium314/keyboard/theming/settings/ThemePreview.kt \
        app/src/main/res/values/strings.xml app/src/main/res/values-en-rGB/strings.xml \
        app/src/main/res/values-en-rAU/strings.xml app/src/main/res/values-en-rCA/strings.xml \
        app/src/main/res/values-en-rIN/strings.xml
git commit -m "theming: draw key labels bold when a theme asks for it"
```

---

### Task 4: `borderWidthDp` comes out

**Files:**
- Modify: `app/src/main/java/helium314/keyboard/theming/ThemeTokens.kt` (the field and its comment)
- Modify: `app/src/main/java/helium314/keyboard/theming/KbThemeFile.kt` (the `Shape` DTO at `:83`
  and the two mappings at `:208` and `:300`)
- Modify: `app/src/main/java/helium314/keyboard/theming/ThemeDrawables.kt` (the KDoc sentence that
  names it)
- Test: `app/src/test/java/helium314/keyboard/theming/KbThemeFileTest.kt`

**Interfaces:** `ShapeTokens.borderWidthDp` and the file's `borderWidthDp` key stop existing.

**No red-green cycle here, and why.** Removing a field cannot break reading a file whose unknown
keys are ignored, so the guard test below passes before the removal as well as after. Write it,
watch it pass, remove the field, watch it still pass — and ledger that as a ruling rather than
dressing it up as a cycle. What it guards is the next person who changes the reader: without
`ignoreUnknownKeys` this test goes red, and that is exactly when someone needs to know.

- [ ] **Step 1: Write the guard test**

```kotlin
/**
 * A border width needs a border colour, and the token model deliberately holds no colour, so the
 * token came out rather than being finished. Files written while it existed must still import:
 * the reader has `ignoreUnknownKeys`, and this is what pins that.
 */
@Test fun aFileStillCarryingBorderWidthImportsWithoutIt() {
    val json = specExample.replace("\"keyRadius\":12", "\"keyRadius\":12,\"borderWidthDp\":2")
    val shape = ThemeStore.get(context, okName(json))?.shape
    assertEquals(12f, shape?.keyRadiusDp)
    assertEquals(1.15f, shape?.keyGapScale)
}
```

- [ ] **Step 2: Run it and verify it passes, with the field still there**

Run: `./gradlew testRunTestsUnitTest -PtestBuildType=runTests -PskipNetworkTests --tests "*KbThemeFileTest*"`
Expected: PASS. A failure here means the file's `Shape` DTO or the mapping is not what this task
assumes — stop and read them before removing anything.

- [ ] **Step 3: Remove the field**

Out of `ShapeTokens` with its comment, out of `KbThemeFile.Shape`, out of both mappings, and the
sentence in `ThemeDrawables`' KDoc trimmed to what remains true — the 1dp bevel it also describes
is still not reproduced, so only the clause naming the token goes.

- [ ] **Step 4: Run the whole suite**

Run: `./gradlew testRunTestsUnitTest -PtestBuildType=runTests -PskipNetworkTests`
Expected: every class `failures="0" errors="0"`.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/helium314/keyboard/theming/ThemeTokens.kt \
        app/src/main/java/helium314/keyboard/theming/KbThemeFile.kt \
        app/src/main/java/helium314/keyboard/theming/ThemeDrawables.kt \
        app/src/test/java/helium314/keyboard/theming/KbThemeFileTest.kt
git commit -m "theming: drop the border width token"
```

---

### Task 5: On the phone

Not runnable from a container. Build `optimized`, install over the existing build, and check:

- [ ] With **Schedule** picked, the two rows appear; with any other mode they do not.
- [ ] Each row opens a time dialog, and the time shown afterwards is in the phone's own format
      (switch the phone to 12-hour time and look again).
- [ ] The line below says which theme is active, and says the schedule selects nothing when both
      times are set the same.
- [ ] Set the window to start a minute from now, close settings, and open the keyboard after the
      boundary: it comes up in the other slot.
- [ ] Open and close the keyboard a few times after that: it must **not** flicker or rebuild each
      time — nothing visible should change at all.
- [ ] Turn **Bold key labels** on: the preview and the real keys both go bold. Turn it off: both
      come back, without restarting the keyboard.
- [ ] Import a `.kbtheme` exported before this change: it still imports.
