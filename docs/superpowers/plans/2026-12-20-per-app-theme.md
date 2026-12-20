<!-- SPDX-License-Identifier: GPL-3.0-only -->
# Theme per app (F11) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or
> superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`)
> syntax for tracking.

**Goal:** A named app can be given a day theme and a night theme, and the keyboard uses them in that
app — colours and the fork's own tokens — with no flash on switching apps and no cost where nothing
is configured.

**Architecture:** One fork-owned object, `theming/perapp/AppThemes`, holds the stored pairs and the
app being typed into, and answers the one question the rest of the app asks. Two read hooks put its
answer in front of the existing slot lookup, one write line sets the current app where the package is
already in scope, and one remembered field in `KeyboardSwitcher` makes the view rebuild when the
resolved name moves — the shape F10 established with `builtForNight`. The settings UI is two dialogs
off the theme editor, so no navigation route is added.

**Tech Stack:** Kotlin, Compose Material3, `kotlin.test` with Robolectric, `adb` + `dumpsys gfxinfo`
for the measurement. No new dependency.

**Spec:** `docs/superpowers/specs/2026-12-20-per-app-theme-design.md`

## Global Constraints

- No new dependency, no new manifest permission, no network.
- New strings go to `app/src/main/res/values/strings.xml` **and** `values-en-rGB`, `-rAU`, `-rCA`,
  `-rIN`. No Czech, no other locale, nothing in `fastlane/`.
- GPL-3.0 header (`// SPDX-License-Identifier: GPL-3.0-only`) on every new file.
- Logic stays in the fork's own files. The only upstream edits this plan allows are: one term in
  `KeyboardTheme.getColorsForCurrentTheme`, one call in `KeyboardTheme.renameUserColors`, one line in
  the `SettingsValues` constructor beside the existing `SuggestionOverride.rememberApp` call, and in
  `KeyboardSwitcher` one field, one condition term and one assignment. **No test-only seam in
  `LatinIME.java` or `KeyboardSwitcher.kt`.**
- `./gradlew assembleDebug` and `./gradlew testRunTestsUnitTest -PtestBuildType=runTests
  -PskipNetworkTests` both pass at the end of every task; the suite is 96 classes with zero failures
  before this plan starts.
- No timer, alarm or tick in the keyboard's process; nothing reacts after the keyboard window is up.
- The module has no Compose test dependencies (`app/build.gradle.kts:319-329`), so no task may plan a
  Compose test.

## Review Focus

Inputs the spec implies and an obvious reading would get wrong. Each is pinned by a test in the task
that owns the code.

1. **Nothing configured** — the lookup must come to nothing and the gate must answer *no change*, or
   every keyboard open rebuilds the view. Anti-goals 1 and 3. (Task 2)
2. **Two apps naming the same theme** — switching between them must not rebuild. The gate compares
   names, not packages, and that is what makes this true. (Task 2)
3. **The keyboard's own package** — it clears the current app instead of leaving it, so the keyboard
   drawn over the app's own settings shows the global theme and not the last app's. Anti-goal 4.
   (Tasks 1 and 2)
4. **A package that extends another** — `cz.x` must not carry `cz.x.pro`, the case
   `SuggestionOverride.isForced` was written for. (Task 1)
5. **A package whose own name looks like the key scheme** — the slot lives in the prefix exactly so
   that a package containing `_night` cannot be mistaken for another package's night key; the prefix
   scan must split `theme_app_day_com.foo.my_night` as the day key of `com.foo.my_night`. (Task 1)

---

## File structure

| file | responsibility |
|---|---|
| `theming/perapp/AppThemes.kt` (new) | the stored pairs, the current app, and the one lookup. All of the decision; no Android UI, no Compose. |
| `theming/ThemeResolver.kt` | one accessor gains the per-app term; one new pure function for the gate. |
| `theming/settings/AppThemesDialog.kt` (new) | the configured-apps list, the add-app picker. |
| `theming/settings/AppThemePickerDialog.kt` (new) | one slot's theme choice, with *None*. |
| `theming/settings/ThemeEditorScreen.kt` | one row that opens the dialog. |
| `keyboard/KeyboardTheme.kt` (upstream) | one term in the colour lookup, one call in rename. |
| `latin/settings/SettingsValues.java` (upstream) | one line setting the current app. |
| `keyboard/KeyboardSwitcher.kt` (upstream) | the remembered name and the gate term. |
| `tools/measure-keyboard-show.sh` (new) | the measurement, run by hand against the phone. |

---

### Task 1: `AppThemes` — the stored pairs and the current app

**Files:**
- Create: `app/src/main/java/helium314/keyboard/theming/perapp/AppThemes.kt`
- Test: `app/src/test/java/helium314/keyboard/theming/perapp/AppThemesTest.kt`

**Interfaces:**
- Consumes: `helium314.keyboard.latin.utils.prefs`, nothing else.
- Produces:
  ```kotlin
  object AppThemes {
      const val PREF_DAY_PREFIX = "theme_app_day_"
      const val PREF_NIGHT_PREFIX = "theme_app_night_"

      fun themeFor(prefs: SharedPreferences, packageName: String?, night: Boolean): String?
      fun pairFor(prefs: SharedPreferences, packageName: String?): Pair<String?, String?>
      fun configuredApps(prefs: SharedPreferences): Map<String, Pair<String?, String?>>
      fun setThemeFor(context: Context, packageName: String, night: Boolean, themeName: String?)
      fun renameTheme(prefs: SharedPreferences, from: String, to: String)   // used in Task 3
      fun rememberApp(packageName: String?, ownPackageName: String)
      val current: String?
      fun activeOverride(context: Context, night: Boolean): String?
  }
  ```
  `activeOverride` is `themeFor(context.prefs(), current, night)` — the one call Task 2's hooks make,
  so no caller handles the current app itself. With no current app it answers null without reading a
  preference, which is what makes an unconfigured phone cost nothing.
  `themeFor` and `configuredApps` take `SharedPreferences`, not a `Context`, so the JVM test needs no
  Android — the trade `SuggestionOverride.isForced` and `AutoCapsOverride.widen` both make.
  `pairFor` is `day to night`. `current` has a private setter and is `@Volatile`.

- [ ] **Step 1: Write the failing tests**

In `AppThemesTest`, Robolectric with `ApplicationProvider`, mirroring `SuggestionOverrideTest`'s
shape, with a `@BeforeTest` that removes every key starting `theme_app_` and sets `rememberApp(null, "x")`
back to a known state.

| test name | what it pins |
|---|---|
| `noEntryIsNull` | `themeFor` on an empty store, both slots |
| `theDayAndNightHalvesAreIndependent` | set night only; night reads back, day is null *(the half-set pair)* |
| `aBlankStoredValueIsTheSameAsUnset` | store `""`; reads null |
| `aNullOrBlankPackageMatchesNothing` | null and `"  "`, both slots |
| `onePackageDoesNotCarryOneThatExtendsIt` *(Review Focus 4)* | entry for `cz.x`; `cz.x.pro` reads null |
| `aPackageWhoseNameLooksLikeTheKeySchemeStillSplits` *(Review Focus 5)* | entries for `com.foo.my` and `com.foo.my_night`; each reads its own two halves, and `configuredApps` lists both with the right pairs |
| `configuredAppsListsOnlyWhatWasSet` | two apps, one half-set; nothing else in the map |
| `clearingBothHalvesRemovesTheEntry` | `setThemeFor(..., null)` twice; `configuredApps` is empty and no `theme_app_` key remains |
| `theCurrentAppIsTheAppBeingTypedIn` | `rememberApp("cz.x", "cz.olda.keyboard.debug")` then `current == "cz.x"` |
| `theKeyboardsOwnPackageClearsTheCurrentApp` *(Review Focus 3)* | remember `cz.x`, then remember the own package; `current` is null |
| `aBlankPackageClearsTheCurrentApp` | the no-editor-info case does not leave the previous app standing |
| `activeOverrideFollowsTheCurrentApp` | entry for `cz.x`, `rememberApp("cz.x", own)`; `activeOverride` is it, and null once the own package clears it |

- [ ] **Step 2: Run them and verify they fail**

Run: `./gradlew testRunTestsUnitTest -PtestBuildType=runTests -PskipNetworkTests --tests "*AppThemesTest*"`
Expected: FAIL with "Unresolved reference 'AppThemes'".

- [ ] **Step 3: Implement `AppThemes`**

`configuredApps` scans `prefs.all.keys` for the two prefixes, strips the matching one, and folds the
two halves per package — the same prefix-scan shape `KeyboardTheme.getExistingThemeNames` uses. The
KDoc states, in its own words: why the slot is a prefix and not a suffix (an underscore is legal in a
package name, so `theme_app_<pkg>_night` is ambiguous); why `current` is a field and not a preference
(`Settings.reloadOnChanged` is true for any key off its short list, so storing it would reload every
setting on every focus change, from inside the constructor the reload path itself calls); and why the
own package *clears* `current` where `SuggestionOverride.rememberApp` only returns.

- [ ] **Step 4: Run them and verify they pass**

Run: the command from Step 2. Expected: PASS, 11 tests, 0 failures.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/helium314/keyboard/theming/perapp/AppThemes.kt \
        app/src/test/java/helium314/keyboard/theming/perapp/AppThemesTest.kt
git commit -m "theming: per-app theme pairs and the app being typed into"
```

---

### Task 2: the override reaches the keyboard

**Files:**
- Modify: `app/src/main/java/helium314/keyboard/theming/ThemeResolver.kt`
- Modify: `app/src/main/java/helium314/keyboard/keyboard/KeyboardTheme.kt` (upstream — one term)
- Modify: `app/src/main/java/helium314/keyboard/latin/settings/SettingsValues.java` (upstream — one line in an existing hunk)
- Modify: `app/src/main/java/helium314/keyboard/keyboard/KeyboardSwitcher.kt` (upstream — a field, a term, an assignment)
- Test: `app/src/test/java/helium314/keyboard/theming/ThemeResolverTest.kt`
- Test: `app/src/test/java/helium314/keyboard/theming/perapp/AppThemesSettingsTest.kt` (new)

**Interfaces:**
- Consumes: all of Task 1.
- Produces, on `ThemeResolver`:
  ```kotlin
  fun themeChanged(builtForTheme: String?, context: Context): Boolean
  ```
  `builtForTheme != activeThemeName(context)`. Pure in the same sense `ThemeSlots.slotChanged` is, and
  for the same reason: the gate's decision is then testable without a keyboard. It logs, at `Log.i`,
  only when it answers true — that log line is what the measurement in Task 5 counts.

- [ ] **Step 1: Write the failing tests**

In `ThemeResolverTest`, beside the existing slot tests (they already have `putBothSlots` and the
`theme_bundle_` cleanup; extend `clearThemeState` with the two `theme_app_` prefixes and reset
`AppThemes.rememberApp(null, "x")`):

| test name | what it pins |
|---|---|
| `theCurrentAppsThemeWinsOverTheSlot` | entry for the current app; `activeThemeName` is it, and `keyGapScale` follows the per-app theme's bundle |
| `anotherAppsEntryChangesNothing` | entry for a different package; the slot's theme stands |
| `theNightHalfIsUsedAtNight` | `@Config(qualifiers = "night")`, both halves set, night half wins |
| `theSlotStandsForTheHalfThatIsUnset` | night half only, day device, slot's theme stands |
| `nothingConfiguredChangesNothing` *(Review Focus 1)* | current app set, no entries at all; `activeThemeName` equals the slot's |
| `theGateIsFalseWhenTheNameHasNotMoved` *(Review Focus 1)* | `themeChanged(activeThemeName(context), context)` is false |
| `theGateIsTrueWhenTheAppBringsAnotherTheme` | built for the slot's theme, current app names another; true |
| `twoAppsNamingTheSameThemeDoNotRebuild` *(Review Focus 2)* | two packages, same theme name; the gate is false across the switch |
| `nothingBuiltYetIsAChange` | `themeChanged(null, context)` is true |

And in `AppThemesSettingsTest`, built on `SuggestionOverrideSettingsTest`'s scaffolding (it already
constructs a real `SettingsValues` through Robolectric with
`InputAttributes(EditorInfo(), false, packageName)`): constructing `SettingsValues` for a package sets
`AppThemes.current` to it, and constructing it for the keyboard's own package clears it
*(Review Focus 3)*.

- [ ] **Step 2: Run them and verify they fail**

Run: `./gradlew testRunTestsUnitTest -PtestBuildType=runTests -PskipNetworkTests --tests "*ThemeResolverTest*" --tests "*AppThemesSettingsTest*"`
Expected: FAIL with "Unresolved reference 'themeChanged'".

- [ ] **Step 3: Put the per-app term in front of the slot lookup**

In `ThemeResolver.activeThemeName`, the per-app override first, then the slot preference; implement
`themeChanged` beside it. The KDoc records that `forceTheme` is deliberately *not* read here, and why
(design doc, "Two read hooks").

- [ ] **Step 4: Hook the colours and the current app**

`KeyboardTheme.getColorsForCurrentTheme` (`:141`): one term in the existing `themeName` expression,
after `SettingsActivity.forceTheme` and before the two slot preferences.
`SettingsValues` (`:193`): `AppThemes.rememberApp(mInputAttributes.mTargetApplicationPackageName, context.getPackageName());`
on the line after the existing `SuggestionOverride.rememberApp` call, so it runs before `mColors` is
built at `:322` in that same constructor.

- [ ] **Step 5: Add the gate term**

In `KeyboardSwitcher`, beside `builtForNight`: a `private var builtForTheme: String? = null`, the term
`|| ThemeResolver.themeChanged(builtForTheme, context)` at the end of the existing condition, and
`builtForTheme = ThemeResolver.activeThemeName(context)` inside the reload block next to
`builtForNight = ...`.

- [ ] **Step 6: Run the tests and the build**

Run: the command from Step 2. Expected: PASS, 0 failures.
Run: `./gradlew assembleDebug`. Expected: BUILD SUCCESSFUL.

- [ ] **Step 7: Commit**

```bash
git add app/src/main/java/helium314/keyboard/theming/ThemeResolver.kt \
        app/src/main/java/helium314/keyboard/keyboard/KeyboardTheme.kt \
        app/src/main/java/helium314/keyboard/latin/settings/SettingsValues.java \
        app/src/main/java/helium314/keyboard/keyboard/KeyboardSwitcher.kt \
        app/src/test/java/helium314/keyboard/theming/ThemeResolverTest.kt \
        app/src/test/java/helium314/keyboard/theming/perapp/AppThemesSettingsTest.kt
git commit -m "theming: use the app's own theme where one is set for it"
```

---

### Task 3: renaming a theme carries its entries

**Files:**
- Modify: `app/src/main/java/helium314/keyboard/theming/perapp/AppThemes.kt`
- Modify: `app/src/main/java/helium314/keyboard/keyboard/KeyboardTheme.kt` (upstream — one call)
- Test: `app/src/test/java/helium314/keyboard/theming/perapp/AppThemesTest.kt`

**Interfaces:** `AppThemes.renameTheme(prefs, from, to)`, declared in Task 1's block.

- [ ] **Step 1: Write the failing tests**

| test name | what it pins |
|---|---|
| `renamingAThemeMovesEveryEntryNamingIt` | two apps naming `Ink`, one naming `Other`; after the rename the first two name `Ink 2` and the third is untouched |
| `renamingMovesOneHalfOfAPairOnly` | an app whose day half is `Ink` and night half `Other` |
| `renamingSomethingNoEntryNamesChangesNothing` | the common case; no key added or removed |

- [ ] **Step 2: Run them and verify they fail**

Run: `./gradlew testRunTestsUnitTest -PtestBuildType=runTests -PskipNetworkTests --tests "*AppThemesTest*"`
Expected: FAIL with "Unresolved reference 'renameTheme'".

- [ ] **Step 3: Implement it and call it from the rename**

`renameTheme` rewrites every per-app value equal to `from`, in one `edit` block.
In `KeyboardTheme.renameUserColors` (`:446`), call it next to the two slot rewrites, inside the
existing early-return guards so a refused rename moves nothing — the same placement reason the
`ThemeStore.rename` comment already gives one line below.

- [ ] **Step 4: Run them and the whole suite**

Run: the command from Step 2. Expected: PASS.
Run: `./gradlew assembleDebug testRunTestsUnitTest -PtestBuildType=runTests -PskipNetworkTests`
Expected: BUILD SUCCESSFUL; every class in `app/build/test-results/testRunTestsUnitTest/` has
`failures="0" errors="0"`.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/helium314/keyboard/theming/perapp/AppThemes.kt \
        app/src/main/java/helium314/keyboard/keyboard/KeyboardTheme.kt \
        app/src/test/java/helium314/keyboard/theming/perapp/AppThemesTest.kt
git commit -m "theming: carry per-app entries when a theme is renamed"
```

---

### Task 4: the settings UI

**Files:**
- Create: `app/src/main/java/helium314/keyboard/theming/settings/AppThemesDialog.kt`
- Create: `app/src/main/java/helium314/keyboard/theming/settings/AppThemePickerDialog.kt`
- Modify: `app/src/main/java/helium314/keyboard/theming/settings/ThemeEditorScreen.kt`
- Modify: `app/src/main/res/values/strings.xml` and `values-en-rGB`, `-rAU`, `-rCA`, `-rIN`

**Interfaces:**
- Consumes: `AppThemes`; `ThreeButtonAlertDialog`; `AppsUtils.getPackagesWithNameAndIcon`;
  `SuggestionOverride.lastApp`; `KeyboardTheme.getAvailableDefaultColors`.
- Produces:
  ```kotlin
  @Composable fun AppThemesDialog(onDismissRequest: () -> Unit)
  @Composable fun AppThemePickerDialog(
      title: String,
      night: Boolean,
      selected: String?,
      onDismissRequest: () -> Unit,
      onPicked: (String?) -> Unit,   // null = None
  )
  ```

**No test of its own**, and why: Compose, and the module has no Compose test dependencies. Every rule
it applies is `AppThemes`', and that is tested in Tasks 1 and 3.

- [ ] **Step 1: Add the strings, in the five English files only**

| key | value |
|---|---|
| `theming_per_app` | `Theme per app` |
| `theming_per_app_note` | `Apps listed here use their own themes. Everywhere else the themes above apply.` |
| `theming_per_app_empty` | `No app has its own theme yet.` |
| `theming_per_app_add` | `Add app` |
| `theming_per_app_day` | `Day` |
| `theming_per_app_night` | `Night` |
| `theming_per_app_none` | `None` |
| `theming_per_app_not_installed` | `Not installed` |

- [ ] **Step 2: Write `AppThemePickerDialog`**

A single-choice list inside a `ThreeButtonAlertDialog` with `scrollContent = true`: *None* first, then
`KeyboardTheme.getAvailableDefaultColors(prefs, night)`, then the user's own theme names from the
`user_colors_` / `user_all_colors_` / `user_more_colors_` prefix scan — the same three prefixes
`ColorThemePickerDialog.kt:96` scans. Picking calls `onPicked` and dismisses. No add, rename or delete
rows and no navigation: this dialog chooses, it does not edit.

- [ ] **Step 3: Write `AppThemesDialog`**

Configured apps from `AppThemes.configuredApps`, each row showing the app's icon and label from
`AppsUtils.getPackagesWithNameAndIcon` (loaded on `Dispatchers.IO` in a `LaunchedEffect`, as
`ForcedSuggestionAppsDialog` does) with its two halves beneath it, each half tappable and opening
`AppThemePickerDialog`. A row whose package is not in that list keeps its place, labelled with the
package and `theming_per_app_not_installed`. **Add app** opens a second list — every package from the
same source, filtered by a text field, with `SuggestionOverride.lastApp` offered first — and picking
one adds a row with both halves unset. A half whose stored theme no longer exists is dropped when the
dialog opens. Writing a half calls `AppThemes.setThemeFor` and then
`KeyboardSwitcher.getInstance().setThemeNeedsReload()`, as the mode chips do; clearing both halves
removes the row. Unlike `ForcedSuggestionAppsDialog`, no package name is printed under a label.

- [ ] **Step 4: Add the row to the theme editor**

In `ThemeEditorScreen`, in the mode section after the schedule rows, a row in `ScheduleRow`'s shape
that opens `AppThemesDialog`, with `theming_per_app` as its label and the count of configured apps as
its value, or `theming_per_app_empty` when there are none.

- [ ] **Step 5: Build and check the strings landed in all five English files**

Run: `./gradlew assembleDebug`. Expected: BUILD SUCCESSFUL.
Run: `for f in app/src/main/res/values/strings.xml app/src/main/res/values-en-r{GB,AU,CA,IN}/strings.xml; do echo "$f $(grep -c 'name="theming_per_app' $f)"; done`
Expected: `8` for each of the five.

- [ ] **Step 6: Commit**

```bash
git add app/src/main/java/helium314/keyboard/theming/settings/AppThemesDialog.kt \
        app/src/main/java/helium314/keyboard/theming/settings/AppThemePickerDialog.kt \
        app/src/main/java/helium314/keyboard/theming/settings/ThemeEditorScreen.kt \
        app/src/main/res/values/strings.xml app/src/main/res/values-en-rGB/strings.xml \
        app/src/main/res/values-en-rAU/strings.xml app/src/main/res/values-en-rCA/strings.xml \
        app/src/main/res/values-en-rIN/strings.xml
git commit -m "theming: pick which apps get their own themes"
```

---

### Task 5: the measurement script

**Files:**
- Create: `tools/measure-keyboard-show.sh`

**Interfaces:** none; it talks to `adb` only.

**Why a script and not an instrumented test:** `KeyboardSwitcher.onCreateInputView` needs `latinIME`
set through the private `initInternal`, which only a running IME service calls, so an `androidTest`
cannot build the input view; giving it a seam would mean a hunk in `LatinIME.java` or
`KeyboardSwitcher.kt`, which the Global Constraints forbid for a measurement.

- [ ] **Step 1: Write the script**

Takes two package names and a count (default 12). For each round it brings an app to the front with
`adb shell am start`, focuses its field, waits for the keyboard, and reads the keyboard process's own
frames from `adb shell dumpsys gfxinfo <pkg> framestats`, resetting with `dumpsys gfxinfo <pkg> reset`
between rounds. It reports the median of the frame times per condition and repeats the whole run with
the two apps in the opposite order as a control, printing both — the shape `CLAUDE.md` uses for the
`debug`/`optimized` rows. It also counts `ThemeResolver.themeChanged` log lines over the run from
`adb logcat`, which is the anti-goal 1 check on the real device: the count must equal the number of
*theme changes*, not the number of switches. Not executable from a container; `set -eu`, `adb` chosen
the way `tools/run-device-tests.sh` chooses it, and a usage line that says it must be run from a
machine with the phone attached.

- [ ] **Step 2: Check it parses**

Run: `bash -n tools/measure-keyboard-show.sh`
Expected: no output, exit 0. (It cannot be run without a phone; this is the only check available
here.)

- [ ] **Step 3: Commit**

```bash
git add tools/measure-keyboard-show.sh
git commit -m "tools: measure what a per-app theme costs when the keyboard comes up"
```

---

### Task 6: On the phone

Not runnable from a container. Build `optimized`, install over the existing build, then:

- [ ] Theme editor → **Theme per app** → **Add app**: the list shows app names and icons, the app last
      typed in is near the top, no package names anywhere.
- [ ] Give one app a day theme and a night theme. Type in it: the keyboard uses them, colours *and*
      key shape.
- [ ] Type in an app with no entry: nothing has changed.
- [ ] Switch between the configured app and an unconfigured one several times: no flash.
- [ ] Give a second app the *same* pair, switch between those two: nothing rebuilds, nothing flickers.
- [ ] Cross the schedule boundary inside the configured app: its night half takes over.
- [ ] Open the keyboard's own settings from the configured app and type in the search box: the
      keyboard shows the **global** theme, not the app's.
- [ ] Rename a theme an app uses (theme colours → rename): the app's entry follows the new name.
- [ ] Clear both halves of an app: its row disappears and the app goes back to the global theme.
- [ ] Run `tools/measure-keyboard-show.sh` and report the medians and the rebuild counts.

---
