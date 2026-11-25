# Olda Keyboard — fork of HeliBoard

A private Android keyboard, forked from [HeliBoard](https://github.com/Helium314/HeliBoard) (GPL-3.0,
based on AOSP/OpenBoard). Built and run on one personal phone only — not published, not on the Play Store.

Full feature spec: see the project's spec doc (advanced theming, swipe typing, predictions, text expander).
Ask Olda for the link if it's not already in context.

## Hard rules

- **No `INTERNET` permission, ever.** Every model, dictionary and snippet stays on-device. If a feature
  seems to need the network, stop and flag it instead of adding the permission.
- **Keep HeliBoard's GPL-3.0 license and notices intact.** This is a derivative work, not original code
  that happens to live in the same repo.
- **New features live in their own files/modules**, not scattered edits through HeliBoard's existing
  classes, so `git fetch upstream && git merge upstream/main` stays mergeable. Before changing a shared
  file (e.g. `KeyboardTheme.kt`, `Settings.kt`), check whether the change can instead be a new class that
  hooks in with minimal changes to the original.
- **Re-check upstream monthly**: `git fetch upstream`, review what changed, merge if it doesn't conflict
  with in-progress feature work.
- `applicationId` is `cz.olda.keyboard` (was `helium314.keyboard`) and the display name is "Olda Keyboard"
  (was "HeliBoard") — intentional, so it installs and runs alongside a stock HeliBoard install without
  colliding. Don't revert these.

## What's already built into HeliBoard (don't rebuild it)

Before starting any theming work, read these — most of "advanced theming" already exists upstream:

- `app/src/main/java/helium314/keyboard/latin/common/Colors.kt` — the color token model (`AllColors`,
  `ColorType`, `DefaultColors`, `DynamicColors`).
- `app/src/main/java/helium314/keyboard/keyboard/KeyboardTheme.kt` — theme/style resolution, ~16 built-in
  presets, and **already-separate** light/dark preference keys (`PREF_THEME_COLORS` /
  `PREF_THEME_COLORS_NIGHT`) plus day/night auto-switching (`PREF_THEME_DAY_NIGHT`).
  Material You dynamic colors are already wired in (`THEME_DYNAMIC`).
- `app/src/main/java/helium314/keyboard/settings/screens/ColorsScreen.kt` and
  `app/src/main/java/helium314/keyboard/settings/dialogs/ColorThemePickerDialog.kt` — the existing
  settings UI for picking and customizing colors.

New theming work should extend these (motion/animation tokens, background images, a contrast checker,
`.kbtheme` import/export, per-slot Material You), not re-implement color presets or day/night switching.

## Build

Standard Gradle Android project, single module `app`.

```
./gradlew assembleDebug
```

Debug builds already get `applicationIdSuffix = ".debug"`, so they install side by side with anything
else. CI: `.github/workflows/build-debug-apk.yml` (inherited from upstream, manually triggered) builds
and uploads the APK as a workflow artifact — useful for installing straight to the phone without a
local build.

## Remotes

- `origin` → this private repo.
- `upstream` → `https://github.com/Helium314/HeliBoard.git` — set this up locally if it isn't already:
  `git remote add upstream https://github.com/Helium314/HeliBoard.git`
