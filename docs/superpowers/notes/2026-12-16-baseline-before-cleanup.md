# Baseline before the December 2026 cleanup

Measured on 2026-12-16 at `42ffdeb5` on `main`, the commit the cleanup assignment's line numbers
refer to. Nothing was changed: this note exists so that every later phase has a number to compare
against, and so that "the tests are no worse than before" means something precise.

Machine: Windows 11, JDK 21.0.13 (Microsoft), Gradle 9.7.1, AGP as pinned in the build. The Gradle
daemon was warm, the build cache was not cleared, and `./gradlew clean` ran first (34 s).

## `assembleOptimized`

| | |
|---|---|
| wall clock, after `clean` | **4 min 52 s** (293 s) |
| tasks | 60 actionable: 50 executed, 8 from cache, 2 up to date |
| APK | `TactusKeyboard_4.3-beta2-optimized.apk`, **22 526 367 B** (21.5 MiB) |
| `versionCode` | **4321** (floor 4301 + 20 commits since `29d786b9`) |

The phone currently holds 4319 (installed 2026-12-14), so a build from this commit still updates it.

### What is inside the APK

Phase 3.2 wants to drop dictionaries and ABIs, so the compressed figures are worth keeping. These
are the sizes as stored in the APK, not on disk:

| group | compressed | share of APK |
|---|---|---|
| all 18 `assets/dicts/*.dict` | 14 968 417 B | 66 % |
| of which not `en-US` / `en-GB` | **12 233 225 B** | 54 % |
| all four ABIs of the two `.so` libraries | 1 722 205 B | 7.6 % |
| of which not `arm64-v8a` | **1 282 548 B** | 5.7 % |

Uncompressed the dictionaries are 33.4 MB, which is why they dominate. Dropping the sixteen
non-English dictionaries and the three unused ABIs should take the APK from 22.5 MB to roughly
9.0 MB — about 60 % off — if nothing else changes. That is the number phase 3.2 has to beat or
explain.

## Unit suite

`./gradlew testRunTestsUnitTest -PtestBuildType=runTests -PskipNetworkTests`

| | |
|---|---|
| wall clock | **5 min 57 s** (357 s) |
| tests | **750 completed, 4 failed** |
| exit code | 1 (`:app:testRunTestsUnitTest FAILED`) |

The four failures are all in `helium314.keyboard.ParserTest` (46 cases in that class) and all four
throw the same exception from the same line:

```
java.util.NoSuchElementException: Array contains no element matching the predicate.
    at helium314.keyboard.latin.utils.LayoutUtils.getContent(LayoutUtils.kt:85)
    at ...keyboard_parser.LayoutParser.getLayoutFileContent(LayoutParser.kt:109)
```

- `canLoadKeyboard`
- `de_DE has extra keys`
- `dvorak has 4 rows`
- `popup key count does not depend on shift for (for simple layout)`

**`CLAUDE.md` names a different four.** It records `simpleKey`, `simpleWithLabelPopupHasCode`,
`dvorak has 4 rows` and `labelAndImplicitCodeForPopup`; only `dvorak has 4 rows` still appears.
The count, the class and the cause are unchanged, so this is the same known Robolectric-asset
problem under a set of case names that upstream has since reshuffled — not a new regression. The
three stale names in `CLAUDE.md` should be corrected to the four above.

This is the baseline every later phase is measured against: **750 tests, 4 failures, all
`ParserTest`, all `LayoutUtils.getContent`.**

## `lintOptimized`

| | |
|---|---|
| wall clock | **2 min 1 s** (122 s), reusing the assemble's up-to-date tasks |
| result | **78 errors, 112 warnings, 2 hints**; the build aborts on the errors |

Errors by rule:

| rule | count | where |
|---|---|---|
| `MissingTranslation` | 68 | `res/values/strings.xml`, all upstream |
| `LocalContextGetResourceValueCall` | 7 | upstream Compose screens |
| `RememberReturnType` | 2 | 1 upstream, 1 fork |
| `RememberInComposition` | 1 | upstream |

All 68 translation errors are upstream accessibility strings — the `spoken_*`, `keyboard_mode_*`
and `announce_keyboard_*` families — missing from locale files that upstream itself never filled
in. None is a fork string.

Of the ten remaining errors, nine sit in upstream files (`EmojiSearchActivity.kt:244`,
`AboutScreen.kt:121/122/203`, `BackupRestorePreference.kt:81/231`, `GestureDataScreen.kt:632`,
`LayoutEditDialog.kt:115`, `ColorThemePickerDialog.kt:91`) and exactly one is fork-owned:
`theming/settings/ThemeEditorScreen.kt:72`, a `remember` that returns `Unit`.

So phase 4.4 should put a lint baseline in place rather than fix 78 upstream findings, and the one
fork error is the only candidate worth fixing by hand.

## Carried forward

- The unit-suite failure names in `CLAUDE.md` are stale; phase 1.3 should correct them.
- `docs/superpowers/specs/2026-12-08-ribbon-swipe-trail-design.md:11` also holds a Windows path
  carrying the user name. The assignment lists four such files; this is a fifth.
- `docs/superpowers/notes/2026-11-30-swipe-service-spike.md:7` says `minSdk 21`, which has been 24
  since 2026-12-07 — the same stale fact as the comment in `expander/Placeholders.kt:124`.
- `chore/repo-cleanup` renames `ScoreUnchangedTest` to `SwipeScorerGoldenTest`. Phase 7's F3 refers
  to the old name; after phase 1.1 it is the new one.
