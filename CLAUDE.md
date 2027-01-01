# Tactus keyboard — fork of HeliBoard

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
- **Re-check upstream monthly**, and start by asking whether there is anything to check:
  `gh api repos/Helium314/HeliBoard --jq .pushed_at`. As of 2026-12-18 upstream has published
  **nothing** since the fork point `10638635` (2026-11-15) — the fork is not behind, it is level, and
  a dry-run merge is clean only because merging a commit into its own descendant cannot conflict.
  When it has moved: `git fetch upstream`, review what changed, merge in a branch of its own, and
  merge to main only if it does not conflict with in-progress feature work.
- The display name is **"Tactus keyboard"**, renamed from "Olda Keyboard" on 2026-12-07. It lives in
  more places than the one the first rename touched, which is why the debug build on the phone still
  said "HeliBoard debug" until then:
  - `res/values/donottranslate.xml` → `english_ime_name`
  - `app/src/debug/res/values/strings.xml` **and** `app/src/debugNoMinify/res/values/strings.xml` →
    `english_ime_name` again, for the debug variants
  - `strings_tactus.xml` in `res/values`, `res/values-cs` and both debug source sets →
    `tactus_spell_checker_name`, `tactus_settings_title`, `tactus_spell_checker_settings`
  - `res/values-it/strings.xml` → `show_setup_wizard_icon_summary`, which names the app only there
  - the APK filename prefix in `app/build.gradle.kts`

  Upstream's own `spell_checker_service_name`, `ime_settings` and `android_spell_checker_settings`
  stay exactly as upstream has them, in every language, and nothing uses them. They used to be renamed
  in 55 locale files, which would have conflicted on every translation sync; the price of the change
  is that those three names are English outside Czech. **After a merge, check that no new upstream
  code uses them**: `git grep -nE "spell_checker_service_name|[./]ime_settings|android_spell_checker_settings" -- app/src ':!*/values*'`.

- **New strings go to `strings_tactus.xml`** (`res/values` and `res/values-cs`), not into upstream's
  `strings.xml`. The phone reads more than those two: its locale list is `[en_CZ, cs_CZ, de_CZ]`, and
  Android resolves `en_CZ` to `values-en-rGB`. A string whose British spelling differs from the
  American one needs a copy in `-rGB`, `-rAU`, `-rCA` and `-rIN` too.

  **Do not rename HeliBoard where it refers to the upstream project** rather than to this app — the
  gesture-data screens credit "The HeliBoard Gesture Data Project Contributors" and promote
  Helium314's library project. That is someone else's work and the attribution is theirs.
- `applicationId` stays **`cz.olda.keyboard`** (was `helium314.keyboard`), deliberately *not* renamed
  with the display name: changing it makes Android treat the build as a different app, so it would
  install beside the existing one and orphan its settings, snippets and dictionaries. The suffix is
  what keeps it from colliding with a stock HeliBoard install. Don't revert either of these.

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


## What this fork changes in upstream's own files

No totals here, because every one written down was out of date within days. Ask git, with
`10638635` as the fork point:

```
git diff --diff-filter=M --shortstat 10638635 HEAD                  # upstream files changed, and lines
git diff -U0 10638635 HEAD -- <file> | grep -c '^@@'                # hunks in one file
```

A full ranked list, as of its own date, is in
`docs/superpowers/notes/2026-12-18-upstream-merge-dry-run.md`.

**Merge risk goes by hunks, not lines**, because twenty scattered one-line changes conflict more
readily than one block of two hundred. The files with the most are `keyboard/KeyboardSwitcher.kt`,
`latin/inputlogic/InputLogic.java` and `latin/LatinIME.java`. `settings/WelcomeWizard.kt` is a large
change but one hunk and all deletion, replaced by `settings/onboarding/`.

Most of this is irreducible: the additions are imports, a field or two, and calls into `expander/`,
`autocaps/` and `theming/motion/`, where the logic already lives. The count is high because there are
many hook points, not because logic leaked out of its own files. **Before adding another hook, check
whether an existing one can carry it** — that, and dropping features that are not earning their
place, is what keeps this number down.

## Build

Standard Gradle Android project, single module `app`.

```
./gradlew assembleDebug      # fast edit cycle; debuggable, R8 does not optimize it
./gradlew assembleOptimized  # the one to install on the phone
```

**Install `optimized`, not `debug`.** `debug` is `android:debuggable="true"` and the variant hook in
`app/build.gradle.kts` swaps its proguard config for `dontoptimize.pro`, so R8 shrinks it without
optimizing — it is built for a small APK and a fast edit cycle. Measured on the phone (OnePlus
CPH2493, Android 16), cold start of the settings activity, 12 runs each with a reversed-order
control:

| variant | median `WaitTime` | APK |
|---|---|---|
| `debug` | **663 ms**, and 730 ms on the control run | 25.8 MB, 17 dictionaries (`main_ro.dict` stripped to fit it) |
| `optimized` | **242 ms** | 9.0 MB, 2 dictionaries |

About 2.8× faster to start, and the two ranges (565–710 against 200–314) do not overlap. AGP also
generates a baseline profile for it, which `debug` does not get.

The APK sizes were re-measured on 2026-12-19 and are decimal MB; the earlier 36.4 and 22.5 predate
`KEPT_DICTIONARIES` in `app/build.gradle.kts:76`, which ships **only `main_en-US.dict` and
`main_en-GB.dict`** in `optimized` and drops the other sixteen. That is the bulk of the difference
between the two rows, not R8. The files stay in `assets/`, so keeping one again is a line in that
set, not a `git revert` — but it does mean a language whose dictionary is dropped gets no built-in
suggestions in the variant that goes on the phone, only what the user dictionary has learned. Czech
has no bundled dictionary upstream and never did, so the one on the phone was added by hand and lives
in app data; German is dropped on purpose and stays dropped — Olda confirmed on 2026-12-19 that he
does not type German on the phone, whatever its locale list suggests. Don't raise that one again. The
timings above were measured before the dictionaries were dropped; a smaller APK does not slow it
down, so they stand.

`optimized` uses the debug signing key and the same `.debug` applicationId suffix, so it installs
*over* the debug build and keeps its settings, snippets and dictionaries. `release` is unsigned and
cannot be installed as it stands.

CI: `.github/workflows/build-debug-apk.yml` (inherited from upstream, manually triggered) builds and
uploads the APK as a workflow artifact. **It builds `assembleOptimized`**, despite the filename: the
variant worth installing is the one CI should hand you, and the name is upstream's.

**That artifact is for checking a build, not for installing it.** `optimized` signs with
`signingConfigs["debug"]`, and the debug keystore does not exist on a GitHub runner, so AGP
generates a fresh one — the APK comes back signed with a key that is not the one on the phone.
Android refuses an update across a signature change, so installing it would mean uninstalling the
keyboard first and losing its settings, snippets and learned dictionaries. To install over an
existing Tactus build, build on the machine that holds the debug keystore, or attach that APK to a
release.

**The same trap catches a cloud session, and "attach it to a release" does not escape it.** A
Claude Code cloud container is reclaimed when the session ends; `~/.android/debug.keystore` goes
with it, and the next container's first build generates a new one. Every release from
`tactus-20261207-full` to `tactus-2026-12-18` is signed with certificate SHA-256
`a3038f37504af0663fbd9cc9ff8abe33b36e5b8b61c7a3d429c468ddd085c4d3`; the container of 2026-12-18
17:58 signs with `03088dcd…` instead, so an APK it builds cannot update the keyboard on the phone,
whatever it is attached to. **Check the signature before publishing an APK as a release**, against
the previous release and not against a memory of it:

```
apksigner verify --print-certs <apk> | grep -i 'SHA-256 digest'
```

The fix is not to commit the keystore (the repository is public) or to put it in GitHub Secrets
(same reason, and deliberately not done). It is to build on the machine that holds the key, or to
hand that keystore to the session that is cutting the release, and to keep a copy of it somewhere
durable: it is the only thing standing between an update and an uninstall. The workflow carries the same warning in a comment above its build step; keep the two in
step. Putting the debug keystore into GitHub Secrets would make the CI artifact installable, and is
deliberately **not** done: this repository is public.

**Launch the finished file before publishing it**, in an emulator (never on the phone, the script
refuses):

```
tools/smoke-test.sh <apk>   # installs it, opens the settings and the keyboard, fails on a crash
```

An x86_64 emulator needs `-PallAbis` in the build. `smoke-test.yml` runs the same script on pull
requests, on an APK of its own, so it does not replace running it on the one that gets released. The
unit suite and lint never start an APK. `versionName` ends with the commit's time in UTC, the one
`versionCode` counts to, so the file name and the About screen say which build it is.

`build-test-auto.yml` runs the unit suite with
`-PtestBuildType=runTests -PskipNetworkTests`; a green run there is **zero** failures, as of
2026-12-16. It used to be four, all in `ParserTest`, written off as a Robolectric quirk. They
were not: `LayoutType.folder` built an **asset** path with `File.separator`, which is `/` on
Android and so right by accident there, and `\` on a Windows development machine, where
`assets.list("layouts\main")` answers an empty array instead of 82 layouts. Fixed, not skipped —
if you see those four again, something regressed.

**On-device (`androidTest`) tests go through `tools/run-device-tests.sh`, never through
`./gradlew connectedInstrumentedAndroidTest`.** AGP's connected-test task uninstalls the app when it
finishes, and the uninstall takes the app's data with it — keyboard settings, every text-expander
snippet, any hand-added dictionary. It cost exactly that on 2026-11-29 and again on 2026-12-14, and
the second time it also destroyed the report the run had just produced, because reports are written
under `getExternalFilesDir()`, inside the directory the uninstall removes. The script installs with
`adb install -r`, runs the suite with `am instrument`, captures logcat to a local file for the whole
run, and pulls the on-device reports off the phone afterwards. The instrumented variant still
installs *over* the keyboard in daily use — the tests read the app's own dictionaries, so they have
to run as the app — so when the run ends the script builds and installs `optimized` and re-selects
the IME; `--keep` leaves the test build in place for repeated runs, `--restore` does the reinstall
on its own. It cannot put the previously installed APK back instead, and does not try: `versionCode`
is derived from the commit count, so the test build always outnumbers it, Android rejects the
downgrade, and `install -d` waives that only for a debuggable package — which no installable variant
here is. Building `optimized` at the same commit avoids it, both variants deriving the same
`versionCode`.

## Remotes

- `origin` → `https://github.com/oldrichfrydrych-ux/heliboard-fork.git`. **It is public**, despite the
  "private keyboard" in the heading above — that describes who the app is built for, not the
  repository's visibility. Nothing secret belongs in it: no keystores, no signing material, no
  GitHub Secrets holding either.
- `upstream` → `https://github.com/Helium314/HeliBoard.git` — set this up locally if it isn't already:
  `git remote add upstream https://github.com/Helium314/HeliBoard.git`
