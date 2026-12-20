<!-- SPDX-License-Identifier: GPL-3.0-only -->
# Theme per app (F11) — design

**Date:** 2026-12-20  **Size:** project (full design; builder check run before hand-over)

## Intent

Assignment item F11, in full: *"Motiv podle aplikace. V návrhu motivů odloženo
(docs/superpowers/specs/2026-11-25-advanced-theming-design.md:41). Seznam aplikací s vlastním motivem
v nastavení. Přepnutí mezi aplikacemi nesmí způsobit viditelné probliknutí ani zpomalit vysunutí
klávesnice; změř to."*

The keyboard should be able to look different in a named app from how it looks everywhere else — so
it matches the app it is typing into, or so it is visible at a glance which app that is. The
advanced-theming design cut this as P3 on 2026-11-25; this turns it on.

Olda decided the shape on 2026-12-20: **a pair per app, a day theme and a night theme**, so the
day/night schedule built in F10 keeps working inside a configured app and simply reaches into two
different slots.

## What is true today

- Every token and every colour funnels through one decision. `ThemeResolver.activeThemeName`
  (`theming/ThemeResolver.kt:39`) returns one of two preferences by slot, and
  `KeyboardTheme.getColorsForCurrentTheme` (`keyboard/KeyboardTheme.kt:135`) makes the same choice
  for colours. Nothing else in the app picks a theme name.
- The package name being typed into is already in scope where the colours are built:
  `SettingsValues.java:322` calls `getColorsForCurrentTheme(context)` and `:193` already reads
  `mInputAttributes.mTargetApplicationPackageName` to call `SuggestionOverride.rememberApp`.
- `LatinIME.onStartInputViewInternal` reloads settings on a different text field (`:812`) and then
  calls `updateKeyboardTheme` (`:817`) — both **before** the keyboard window for that field is
  shown. Switching apps always means a different text field, so the colours are already rebuilt on
  every app switch.
- `KeyboardSwitcher.updateKeyboardThemeAndContextThemeWrapper` decides whether the views are
  rebuilt. None of its terms notices a changed theme *name*: the `KeyboardTheme` object carries the
  style, not the colours, and `Colors.haveColorsChanged` returns false for everything but
  `DynamicColors` (`latin/common/Colors.kt:53`). F10 added `builtForNight` to that gate for exactly
  this reason.
- When it does fire, `updateKeyboardTheme` calls `Settings.loadSettings` and then
  `latinIME.setInputView(onCreateInputView(...))` — a full re-inflation of the input view. That is
  the cost this item has to measure.
- The per-app machinery this needs mostly exists, from F8: `suggestionoverride/SuggestionOverride.kt`
  keeps a package list in one preference and the current app in a volatile field, and
  `settings/dialogs/ForcedSuggestionAppsDialog.kt` picks apps from
  `AppsUtils.getPackagesWithNameAndIcon`, which sees launcher activities only and so needs no
  manifest permission.
- Theme names are listed by scanning preference keys for `user_colors_`, `user_all_colors_` and
  `user_more_colors_` (`KeyboardTheme.kt:435`, and the same scan inline in
  `ColorThemePickerDialog.kt:96`), plus the built-ins from
  `KeyboardTheme.getAvailableDefaultColors(prefs, isNight)`.
- The settings screens' previews drive the theme through `SettingsActivity.forceTheme` and
  `forceNight`, which already win over the stored slots.

## Goals

- A named app can be given a day theme, a night theme, or one of the two, and the keyboard uses them
  in that app for **both** colours and the fork's own shape, typography and motion tokens.
- Which apps are configured, and with what, is visible and editable in settings, without the user
  ever seeing a package name.
- Everywhere else, and in an app with no entry, nothing changes at all.
- The schedule, the four-way mode and the settings preview keep working inside a configured app.
- Switching between two apps with different themes shows no flash, and the measured cost of the
  keyboard appearing is reported rather than asserted.

## Non-goals

- Per-app key **style** (Material / Holo / Rounded) or key borders. Those are global preferences
  outside the theme bundle (`PREF_THEME_STYLE`, `PREF_THEME_KEY_BORDERS`); a per-app theme changes
  colours and tokens, not the style the drawables come from.
- Per-app anything else: height, layout, language, toolbar.
- Wildcards, package prefixes or categories of apps. Exact package names only, as
  `SuggestionOverride.isForced` already insists for the same reason.
- Deriving a theme from the app's own colours. That is Material You per app, a separate idea, and
  there is no API that gives another app's palette.
- An entry that also pins the slot ("always dark in this app"). Olda chose the pair instead; the
  same effect comes from naming the same theme in both halves of a pair.
- Editing the **tokens** of a theme that only an app uses. `ThemeEditorScreen` edits whichever theme
  the live global slot names (`:83-87`), so shape, typography and motion can be tuned only for a
  theme that currently sits in a slot; colours can be edited for any theme through the existing
  picker. A theme chosen only for one app is therefore recolourable but not tunable, and the way
  round it is to put it in a slot for as long as the tuning takes. Teaching the editor to open on a
  named theme means a route with an argument in `SettingsNavHost.kt`, which is exactly the cost this
  design avoids by choosing a dialog; it is a clean separate item for when this starts to bite.
  (Olda's call, 2026-12-20.)
- Per-app background images. `Settings.readUserBackgroundImage` is keyed by night and orientation
  only, and reaching into it is its own change.

## Anti-goals

These would make the feature a failure even if it worked:

1. **A rebuild on every keyboard open.** The gate must answer "no change" whenever the resolved name
   has not moved. This is F10's first anti-goal again, and the same mistake is available here.
2. **A visible flash on switching apps.** The rebuild has to stay on the pre-show path it is on
   today. Anything that reacts after the window is up — a listener, a post, a second pass — buys a
   flash.
3. **A cost paid by people with no entries.** With nothing configured, the lookup must come to
   nothing: no theme-name scan, no `prefs.all`, no JSON.
4. **A per-app theme leaking into the settings screens.** The theme thumbnails, the colour editor
   and the theme editor's live preview must keep showing what they are previewing, not whatever the
   keyboard last typed into.
5. **A package name shown to the user while choosing.** The picker shows app names and icons, and
   unlike `ForcedSuggestionAppsDialog`, which prints the package under the label, it shows no
   package at all. The one exception is a configured app that is no longer installed, or that has
   no launcher activity: there is no name or icon to show for it, and silently dropping the entry
   would throw away a setting the user made. Such a row keeps its place, labelled by its package and
   marked as not installed, so reinstalling the app brings the entry back to life.

## Constraints

- No new dependency, no new manifest permission, no network (`CLAUDE.md`).
- New strings go to `values/strings.xml` and `values-en-rGB`, `-rAU`, `-rCA`, `-rIN` only; no Czech,
  no other locale, nothing in `fastlane/`.
- GPL-3.0 header on every new file.
- Logic lives in the fork's own files. `KeyboardSwitcher.kt` is the fork's riskiest at 26 hunks,
  `SettingsValues.java` and `KeyboardView.java` at 14 each; `KeyboardTheme.kt` at 5 hunks is the
  cheapest of the files this has to touch, which is why the colour hook goes there.
- `./gradlew assembleDebug` and the unit suite (`-PtestBuildType=runTests -PskipNetworkTests`,
  96 classes, zero failures) pass at the end of every task.
- On-device tests go through `tools/run-device-tests.sh`, never
  `connectedInstrumentedAndroidTest`, which uninstalls the app and takes its data with it.
- The module has no Compose test dependencies, so none of the UI can be tested in the suite.

## Approaches

Three were considered on 2026-12-20; Olda picked the first.

| | how the override is read | storage | cost |
|---|---|---|---|
| **1 (picked)** | a volatile "app being typed into" field, consulted inside `activeThemeName` and `getColorsForCurrentTheme` | two preference keys per package | 2 read hooks, 1 write line in an existing hunk, 1 gate term |
| 2 | the same, but the theme picker is upstream's `ColorThemePickerDialog` driven by a synthetic `Setting` | the same | saves one dialog; pays with a 14-hunk upstream file, navigation into the colour editor from a per-app context, and `SettingsContainer` rejecting duplicate keys |
| 3 | the package threaded through as a parameter | the same | no mutable state; but half of `ThemeResolver`'s callers are upstream files with no package in scope, so it needs new hooks in exactly the most expensive files |

Two preference keys per package rather than one packed string because theme names are user-chosen
and may contain a comma or an `=`; separate keys need no escaping, and the configured list is then a
prefix scan of the preferences, which is how theme names themselves are listed.

## The design

**`theming/perapp/AppThemes.kt`** — new, the whole decision:

- `const val PREF_DAY_PREFIX = "theme_app_day_"` and `PREF_NIGHT_PREFIX = "theme_app_night_"`, so
  one app's entry is `theme_app_day_<package>` and `theme_app_night_<package>`. The slot is in the
  **prefix, not a suffix**: an underscore is legal in a package name, so `theme_app_com.foo.my_night`
  would be both the night key of `com.foo.my` and the day key of `com.foo.my_night`, and a prefix
  scan could not tell them apart. Two distinct prefixes cannot collide. A theme name is stored as
  it is.
- `fun themeFor(prefs, packageName, night): String?` — the override, or null. Null for a blank
  package, and null for a blank stored value, so clearing a half of a pair is the same as never
  having set it. Takes plain data, not a `Context`, so the JVM test needs no Android — the trade
  `SuggestionOverride.isForced` and `AutoCapsOverride.widen` both make.
- `fun pairFor(prefs, packageName): Pair<String?, String?>`, and `fun configuredApps(prefs): Map<String, Pair<String?, String?>>`
  for the settings list, by prefix scan.
- `fun setThemeFor(context, packageName, night, themeName: String?)` — null removes the key.
- `var current: String?` — volatile, private setter, and `fun rememberApp(packageName, ownPackageName)`
  beside it. It differs from `SuggestionOverride.rememberApp` in one way that matters: the keyboard's
  own package **clears** `current` instead of leaving it alone. `SuggestionOverride` only feeds a
  picker, so a stale value there is harmless; here a stale value means the keyboard drawn over the
  app's own settings keeps the theme of whatever app was typed in last, which is anti-goal 4. The
  picker's "app last typed in" therefore comes from `SuggestionOverride.lastApp`, which already
  exists and already holds exactly that — no second field of our own.

  A field rather than a preference, for the reason `SuggestionOverride` records:
  `Settings.reloadOnChanged` is true for any key off its short list, so storing it would reload every
  setting on every focus change, from inside the constructor that the reload path itself calls.

  The cost of clearing is one extra rebuild when entering the settings from a configured app and one
  on the way back. Both are on the pre-show path, so both are invisible; they are counted by the
  measurement below rather than assumed away.
- `fun activeOverride(context, night): String?` = `themeFor(context.prefs(), current, night)`. One
  in-memory preference read when an app is current, and nothing at all when it is not.

**The resolution order**, unchanged except for the middle term:
`SettingsActivity.forceTheme` (the settings preview) > the per-app theme for the current app in the
live slot > the global slot. Night is still decided by `ThemeSlots`, so the schedule and the
four-way mode apply inside a configured app exactly as outside it.

`ThemeResolver.activeThemeName` deliberately does **not** learn `SettingsActivity.forceTheme`.
Today it reads only the slot, while `getColorsForCurrentTheme` reads `forceTheme` as well, so during
a colour preview the colours belong to the previewed theme and the tokens to the slot's. That
mismatch predates this item and stays its own fix; F11 does not widen it, because `current` is
cleared while the settings are in front (above), so `activeThemeName` answers in the settings exactly
what it answers today.

**Two read hooks:**

- `ThemeResolver.activeThemeName` — the per-app name first, then the slot preference. Every token
  accessor and `ThemeResolver.active` follow from this one function, so shape, typography, motion
  and the theme's background all become per-app with no further change.
- `KeyboardTheme.getColorsForCurrentTheme` (`:141`) — one term added to the existing `themeName`
  expression, after `forceTheme` and before the two slot preferences.

**One write hook:** `AppThemes.rememberApp(...)` next to the existing `SuggestionOverride.rememberApp`
call in the `SettingsValues` constructor (`:193`), which runs before `mColors` is built at `:322` in
that same constructor. No new hunk in that file.

**One gate term**, in `KeyboardSwitcher`, in the shape F10 established: a `builtForTheme: String?`
field beside `builtForNight`, a `|| builtForTheme != ThemeResolver.activeThemeName(context)` term,
and the field recorded inside the reload block. The comparison is of names, so two apps naming the
same theme never rebuild, and an app naming a different one rebuilds once, on the pre-show path.

**The settings UI** is a dialog, not a screen: `theming/settings/AppThemesDialog.kt`, opened from a
row under the mode section of the theme editor, beside the schedule rows. A screen would cost two
more hunks in `SettingsNavHost.kt`; the configured list is normally a handful of apps, and
`ForcedSuggestionAppsDialog` shows this project already does app lists in a dialog. Its content:

```
  Theme per app                                   [dialog]

  ┌─────────────────────────────────────────────┐
  │  [icon]  Signal                              │
  │          Day  Soft Lavender  ·  Night  Ink   │
  │  [icon]  IDOS                                │
  │          Day  —              ·  Night  Ink   │
  │                                              │
  │  + Add app                                   │
  └─────────────────────────────────────────────┘
                                   Cancel     OK
```

- Configured apps only; empty at first, with one line saying what the list is for.
- **Add app** opens the app picker — the list from `AppsUtils.getPackagesWithNameAndIcon`, loaded on
  `Dispatchers.IO`, with the text filter and the last-typed-in app offered near the top, as
  `ForcedSuggestionAppsDialog` does both.
- Tapping either half of a row opens a theme picker: a plain single-choice list of the built-ins for
  that slot (`getAvailableDefaultColors(prefs, night)`) and the user's own themes (the prefix scan),
  with a *None* entry at the top that clears that half. Own dialog, not upstream's, which carries
  add/rename/delete rows and navigation into the colour editor that have no business here.
- An app whose two halves are both *None* leaves the list — that is how an entry is deleted.
- Saving calls `KeyboardSwitcher.getInstance().setThemeNeedsReload()`, as the mode chips do.

**Renaming a theme carries its per-app entries.** `KeyboardTheme.renameUserColors` (`:446`) already
rewrites both global slots and moves the token bundle through `ThemeStore.rename`; per-app keys would
be the only holders left pointing at the old name, so renaming a theme would silently drop the
entries naming it — and the dialog would then delete those halves as stale. `AppThemes.renameTheme(prefs, from, to)`
rewrites every per-app value equal to `from`, called from `renameUserColors` beside the two slot
rewrites. The `prefs.all` scan it needs runs once, in the settings, never on the keyboard's build
path. This is the one place where the colour hook's file gains a second hunk, and it is worth it:
losing a setting without being told is the kind of failure that makes a feature untrustworthy.

**A stored name whose theme has since been deleted** keeps the keyboard working — the tokens fall
back (`ThemeStore.get` returns null) and the colours go through `getThemeColors`' user-theme branch
with nothing to read — but it is *not* quite the global slots' behaviour, which this design
originally claimed and which the F11 branch review corrected. `ColorThemePickerDialog` clears the
live slot when the theme it names is deleted (`if (isSelected) remove(prefKey)`), so a global slot
recovers at once, while a per-app half keeps naming the deleted theme until **Theme per app** is
next opened, and until then that app types on a default-coloured keyboard with nothing on screen to
explain it. Matching the global behaviour would mean a fourth hunk in `ColorThemePickerDialog.kt`,
already 14 hunks of upstream's own code, so it stays as it is: the dialog validates on open, it
offers only names that exist, and it drops a half whose theme is gone. Validating at read time would
mean `prefs.all` — a copy of every preference — on the keyboard's build path, which is
anti-goal 3.

## Left to the builder

- Compose structure of both dialogs, and whether the theme picker is one composable parameterised by
  slot or two call sites.
- Whether `configuredApps` returns a sorted map or the dialog sorts by app label; app label is what
  the user sees, and it is only known once the package list has loaded.
- The exact wording of the new strings, beyond the keys the plan fixes.
- Where in the theme editor the row sits within the mode section.

## Verification

- **Unit, in `AppThemesTest`:** the override wins over the slot; a blank or null package matches
  nothing; one app's package does not carry another whose name extends it (`cz.x` must not match
  `cz.x.pro`, the case `SuggestionOverride.isForced` was written for); a half-set pair falls back to
  the slot for the other half; `configuredApps` lists what was set and nothing else; clearing both
  halves removes the entry; the keyboard's own package is never remembered as current.
- **Unit, in `ThemeResolverTest`:** with a current app and an entry, every token accessor follows
  the per-app theme; with an entry for a different app, none of them do; `forceTheme` still wins.
- **Unit, in a `KeyboardSwitcher`-shaped test or `ThemeSlotsTest`'s neighbour:** the gate term is
  false when the resolved name has not changed and true when it has. (Anti-goal 1.)
- **On the phone, measured, from outside the app.** An instrumented test cannot do this:
  `KeyboardSwitcher.onCreateInputView` needs `latinIME` set through the private `initInternal`,
  which only a running IME service calls, and giving it a test-only seam would mean a hunk in
  `LatinIME.java` or `KeyboardSwitcher.kt` — the two most expensive files on a merge, which the
  constraints above rule out for a measurement. So the measurement is two parts, neither touching an
  upstream file:
  - **Latency**, with a script beside `tools/run-device-tests.sh`: switch between two apps with
    `adb shell am start`, focus a field, and read the keyboard process's own frames from
    `adb shell dumpsys gfxinfo <package> framestats` — 12 switches each for an unconfigured phone,
    two apps sharing a theme, and two apps with different themes, reported as medians with a
    reversed-order control run, the shape `CLAUDE.md` uses for the `debug`/`optimized` rows.
  - **How often it rebuilds**, from the fork's own code: `AppThemes` logs each time the resolved
    name differs from the one last built for. Counting those lines over a scripted run of app
    switches is what tests anti-goal 1 on the real device — a count equal to the number of
    *theme changes*, not to the number of switches.
  If `gfxinfo` turns out to be unusable on this phone, the answer is to report that, not to add the
  seam.
- **On the phone, by eye:** switch between two apps with different themes several times and watch
  for a flash; switch between two apps with the *same* theme and confirm nothing rebuilds; cross the
  schedule boundary inside a configured app and confirm its night half takes over.
