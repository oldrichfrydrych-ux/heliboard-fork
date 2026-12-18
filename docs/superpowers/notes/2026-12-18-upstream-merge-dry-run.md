# The upstream merge, dry run

Assignment item 6.2. The short version: **there is nothing to merge, and the dry run is clean because
upstream has published nothing since the fork point.**

## Upstream has not moved

| | |
|---|---|
| merge base | `10638635`, 2026-11-15 22:25 +0100 |
| `upstream/main` HEAD | `10638635` — **the same commit** |
| upstream commits since the fork point | **0** |
| our commits since the fork point | 220 |

GitHub agrees: `Helium314/HeliBoard` reports `default_branch=main`, `pushed_at=2026-11-15T21:39:09Z`,
`archived=false`. No other upstream branch is newer either — the next most recent activity is
`keyboard_state` at 2026-09-06 and `start_log` at 2025-11-17, both older than the base.

So the fork is not 33 days behind. It is exactly level, and has been since the day it was cut.

```
$ git merge-tree --write-tree main upstream/main          # exit 0, clean
$ git merge-tree --write-tree chore/archive-native-decoder upstream/main   # exit 0, clean
```

Both run for the record. A clean result here means almost nothing: merging a commit into its own
descendant cannot conflict. **Do not read this as evidence that the next real merge will be easy.**

The assignment asked for conflict counts per file and an estimate. The honest answer to both is
zero and none, and that is a fact about upstream's release cadence rather than about this fork. What
the item is actually worth is the other half: knowing where the fork reaches into upstream files, so
that whenever upstream does move, the bill is already known.

## Where this fork reaches into upstream files

Counted against `10638635`, so "upstream file" means a file that exists there and now differs.

| | on `main` | after #40 (archive) |
|---|---|---|
| upstream files touched | 121 | **110** |
| changed lines in them | 2621 | **2390** |
| fork-new files (can never conflict) | 189 | 168 |

Archiving the native decoder gave back 11 upstream files and 231 lines in one move: the eight in
`suggest/core`, `gesture_suggest_policy_factory.h`, `Android.mk` and `NativeFileList.mk`.

Of the 1740 lines this fork **adds** to upstream files, **1155 are code and 585 are comment or
blank** — a third of the apparent intrusion is explanation, which costs nothing at merge time
beyond its own line count.

### Ranked by scatter, not by size

Line count is the wrong ranking for merge cost. Twenty scattered one-line hunks conflict far more
readily than one block of two hundred. Both numbers, after #40:

| file | lines | hunks | lines/hunk |
|---|---|---|---|
| `keyboard/KeyboardSwitcher.kt` | 119 | **22** | **5.4** |
| `latin/inputlogic/InputLogic.java` | 162 | 14 | 11.6 |
| `keyboard/KeyboardView.java` | 109 | 13 | 8.4 |
| `latin/LatinIME.java` | 59 | 13 | 4.5 |
| `latin/utils/Theme.kt` | 63 | 9 | 7.0 |
| `settings/SearchScreen.kt` | 80 | 8 | 10.0 |
| `keyboard/PopupKeysKeyboardView.java` | 65 | 6 | 10.8 |

**The assignment names `InputLogic.java` as the largest intrusion, and by lines it is.** By scatter
it is not the riskiest: `KeyboardSwitcher.kt` is, with 22 hunks averaging five lines, and
`LatinIME.java` is worse per hunk than either. That reordering is the one thing in this note I would
act on.

`WelcomeWizard.kt` tops the line count at 269 and is **all deletion** — the fork replaced it with
`settings/onboarding/`. One hunk, and it cannot conflict with anything except its own deletion
upstream.

## Where the intrusions could be narrowed, and where they could not

Reading what the three biggest actually add:

**`KeyboardSwitcher.kt` — partly narrowable.** Its 22 hunks are two unrelated things.
- *The snippets panel*: one more arm in every `isShowing*`, `visibleKeyboardView` and
  `getKeyboardSwitchState` branch. **Not narrowable.** Choosing which panel shows is this class's
  entire job; a new panel is a new arm in each, and moving that out would mean asking a fork-owned
  class a question upstream's own code has to answer.
- *Motion*: `dimKeyboardOutBehindSheet` and `raiseSheet`, two new private functions plus their call
  sites. **Narrowable.** Both take only `InputViewBinding` and views, so they can become extension
  functions in a fork-owned file — `theming/motion/PanelMotion.kt` — leaving call sites behind. Worth
  perhaps 30 lines and a handful of hunks off the riskiest file in the fork.

**`InputLogic.java` and `KeyboardView.java` — already the right shape.** Their additions are imports,
one or two fields, and calls into `expander/`, `autocaps/` and `theming/motion/`, which is where the
logic already lives. The count is high because there are many *hook points* — `startInput`, cursor
moves, key handling, keyboard swap — not because logic leaked into an upstream file. Narrowing
these further would mean having fewer features, not a tidier fork.

That is the uncomfortable conclusion of this item: **most of the intrusion is irreducible given what
the fork does.** The lever worth pulling is the one already pulled — #40 removed 11 files by dropping
a feature that was not earning its place.

## What the monthly re-check should do differently

CLAUDE.md says to re-check upstream monthly. On this evidence, "re-check" should mean reading
`pushed_at` first and stopping there when it has not moved, rather than fetching and reasoning about
a merge that does not exist. One API call answers it:

```powershell
gh api repos/Helium314/HeliBoard --jq .pushed_at
```

## The full list

121 upstream files on `main`, ranked by changed lines, with hunk counts. The 11 that #40 gives back
are marked.

| lines | +add | -del | hunks | file |
|---|---|---|---|---|
| 269 | +0 | −269 | 1 | `app/src/main/java/helium314/keyboard/settings/WelcomeWizard.kt` |
| 162 | +160 | −2 | 14 | `app/src/main/java/helium314/keyboard/latin/inputlogic/InputLogic.java` |
| 155 | +150 | −5 | 11 | `app/build.gradle.kts` |
| 119 | +115 | −4 | 22 | `app/src/main/java/helium314/keyboard/keyboard/KeyboardSwitcher.kt` |
| 109 | +100 | −9 | 13 | `app/src/main/java/helium314/keyboard/keyboard/KeyboardView.java` |
| 104 | +101 | −3 | 6 | `app/src/main/res/values/strings.xml` |
| 98 | +42 | −56 | 11 | `app/src/main/res/drawable/ic_launcher_foreground.xml` |
| 80 | +67 | −13 | 8 | `app/src/main/java/helium314/keyboard/settings/SearchScreen.kt` |
| 68 | +61 | −7 | 5 | `app/src/main/jni/src/suggest/core/layout/proximity_info_state.cpp` ◂ #40 |
| 65 | +65 | −0 | 6 | `app/src/main/java/helium314/keyboard/keyboard/PopupKeysKeyboardView.java` |
| 63 | +59 | −4 | 9 | `app/src/main/java/helium314/keyboard/latin/utils/Theme.kt` |
| 59 | +56 | −3 | 13 | `app/src/main/java/helium314/keyboard/latin/LatinIME.java` |
| 54 | +54 | −0 | 7 | `app/src/main/java/helium314/keyboard/settings/screens/GestureTypingScreen.kt` |
| 54 | +42 | −12 | 14 | `app/src/main/java/helium314/keyboard/settings/dialogs/ColorThemePickerDialog.kt` |
| 52 | +41 | −11 | 5 | `app/src/main/java/helium314/keyboard/settings/preferences/Preference.kt` |
| 51 | +45 | −6 | 7 | `app/src/main/jni/src/suggest/core/suggest.cpp` ◂ #40 |
| 41 | +40 | −1 | 8 | `app/src/main/java/helium314/keyboard/keyboard/internal/KeyPreviewChoreographer.java` |
| 40 | +38 | −2 | 4 | `app/src/main/jni/src/suggest/core/layout/proximity_info_state.h` ◂ #40 |
| 36 | +36 | −0 | 3 | `app/src/test/java/helium314/keyboard/latin/SuggestTest.kt` |
| 36 | +30 | −6 | 7 | `.github/workflows/build-test-auto.yml` |
| 36 | +25 | −11 | 13 | `app/src/main/java/helium314/keyboard/latin/settings/Settings.java` |
| 35 | +32 | −3 | 9 | `app/src/main/java/helium314/keyboard/keyboard/MainKeyboardView.java` |
| 35 | +25 | −10 | 10 | `.github/workflows/build-debug-apk.yml` |
| 32 | +31 | −1 | 5 | `app/src/main/java/helium314/keyboard/latin/suggestions/SuggestionStripView.kt` |
| 31 | +12 | −19 | 4 | `app/src/main/res/drawable-v24/ic_launcher_background.xml` |
| 30 | +25 | −5 | 3 | `app/src/main/java/helium314/keyboard/latin/suggestions/Suggest.kt` |
| 28 | +20 | −8 | 11 | `app/src/main/java/helium314/keyboard/latin/settings/SettingsValues.java` |
| 26 | +26 | −0 | 5 | `app/src/main/java/helium314/keyboard/latin/suggestions/SuggestionStripLayoutHelper.java` |
| 25 | +23 | −2 | 8 | `app/src/main/java/helium314/keyboard/settings/screens/MainSettingsScreen.kt` |
| 23 | +23 | −0 | 1 | `app/proguard-rules.pro` |
| 21 | +21 | −0 | 1 | `.gitignore` |
| 19 | +8 | −11 | 3 | `app/src/main/java/helium314/keyboard/latin/DictionaryFacilitatorImpl.kt` |
| 18 | +14 | −4 | 5 | `app/src/main/java/helium314/keyboard/keyboard/KeyboardTheme.kt` |
| 16 | +16 | −0 | 2 | `app/src/main/AndroidManifest.xml` |
| 15 | +14 | −1 | 1 | `gradle.properties` |
| 12 | +12 | −0 | 4 | `app/src/main/java/helium314/keyboard/settings/SettingsNavHost.kt` |
| 12 | +12 | −0 | 1 | `app/src/main/jni/src/suggest/core/policy/traversal.h` ◂ #40 |
| 11 | +8 | −3 | 4 | `app/src/main/res/values-en-rGB/strings.xml` |
| 11 | +8 | −3 | 3 | `app/src/main/res/values-en-rIN/strings.xml` |
| 11 | +8 | −3 | 3 | `app/src/main/res/values-en-rCA/strings.xml` |
| 11 | +8 | −3 | 3 | `app/src/main/res/values-en-rAU/strings.xml` |
| 11 | +11 | −0 | 1 | `app/src/main/java/helium314/keyboard/keyboard/internal/DrawingProxy.java` |
| 11 | +10 | −1 | 5 | `app/src/main/java/helium314/keyboard/settings/screens/TextCorrectionScreen.kt` |
| 9 | +8 | −1 | 3 | `app/src/test/java/helium314/keyboard/InputTest.kt` |
| 9 | +8 | −1 | 2 | `app/src/main/jni/src/suggest/policyimpl/gesture/gesture_suggest_policy_factory.h` ◂ #40 |
| 8 | +8 | −0 | 2 | `app/src/main/java/helium314/keyboard/latin/common/Colors.kt` |
| 8 | +6 | −2 | 2 | `app/src/main/jni/src/suggest/core/suggest.h` ◂ #40 |
| 8 | +5 | −3 | 3 | `app/src/main/res/values-cs/strings.xml` |
| 8 | +4 | −4 | 3 | `app/src/main/res/values-it/strings.xml` |
| 7 | +7 | −0 | 1 | `app/src/main/jni/Android.mk` ◂ #40 |
| 7 | +6 | −1 | 2 | `app/src/main/jni/src/suggest/core/dicnode/dic_node.h` ◂ #40 |
| 7 | +6 | −1 | 1 | `app/src/main/jni/src/suggest/core/policy/weighting.h` ◂ #40 |
| 6 | +4 | −2 | 4 | `app/src/main/java/helium314/keyboard/latin/utils/ToolbarUtils.kt` |
| 6 | +4 | −2 | 3 | `app/src/main/java/helium314/keyboard/keyboard/internal/keyboard_parser/floris/KeyCode.kt` |
| 6 | +3 | −3 | 3 | `app/src/main/res/values-uk/strings.xml` |
| 6 | +3 | −3 | 3 | `app/src/main/res/values-tr/strings.xml` |
| 6 | +3 | −3 | 3 | `app/src/main/res/values-pa-rPK/strings.xml` |
| 6 | +3 | −3 | 3 | `app/src/main/res/values-iw/strings.xml` |
| 6 | +3 | −3 | 3 | `app/src/main/res/values-fi/strings.xml` |
| 6 | +3 | −3 | 3 | `app/src/main/res/values-eu/strings.xml` |
| 6 | +3 | −3 | 3 | `app/src/main/res/values-el/strings.xml` |
| 6 | +3 | −3 | 3 | `app/src/main/res/values-da/strings.xml` |
| 6 | +3 | −3 | 3 | `app/src/main/res/values-be/strings.xml` |
| 6 | +3 | −3 | 2 | `app/src/main/res/values-uz/strings.xml` |
| 6 | +3 | −3 | 2 | `app/src/main/res/values-sv/strings.xml` |
| 6 | +3 | −3 | 2 | `app/src/main/res/values-sl/strings.xml` |
| 6 | +3 | −3 | 2 | `app/src/main/res/values-sk/strings.xml` |
| 6 | +3 | −3 | 2 | `app/src/main/res/values-ru/strings.xml` |
| 6 | +3 | −3 | 2 | `app/src/main/res/values-ro/strings.xml` |
| 6 | +3 | −3 | 2 | `app/src/main/res/values-pt/strings.xml` |
| 6 | +3 | −3 | 2 | `app/src/main/res/values-pt-rPT/strings.xml` |
| 6 | +3 | −3 | 2 | `app/src/main/res/values-pt-rBR/strings.xml` |
| 6 | +3 | −3 | 2 | `app/src/main/res/values-pl/strings.xml` |
| 6 | +3 | −3 | 2 | `app/src/main/res/values-nl/strings.xml` |
| 6 | +3 | −3 | 2 | `app/src/main/res/values-ka/strings.xml` |
| 6 | +3 | −3 | 2 | `app/src/main/res/values-is/strings.xml` |
| 6 | +3 | −3 | 2 | `app/src/main/res/values-in/strings.xml` |
| 6 | +3 | −3 | 2 | `app/src/main/res/values-hu/strings.xml` |
| 6 | +3 | −3 | 2 | `app/src/main/res/values-hr/strings.xml` |
| 6 | +3 | −3 | 2 | `app/src/main/res/values-fr/strings.xml` |
| 6 | +3 | −3 | 2 | `app/src/main/res/values-fa/strings.xml` |
| 6 | +3 | −3 | 2 | `app/src/main/res/values-es/strings.xml` |
| 6 | +3 | −3 | 2 | `app/src/main/res/values-es-rUS/strings.xml` |
| 6 | +3 | −3 | 2 | `app/src/main/res/values-de/strings.xml` |
| 6 | +3 | −3 | 2 | `app/src/main/res/values-ca/strings.xml` |
| 6 | +3 | −3 | 2 | `app/src/main/res/values-az/strings.xml` |
| 6 | +3 | −3 | 2 | `app/src/main/res/values-ar/strings.xml` |
| 6 | +3 | −3 | 2 | `app/src/main/res/values-af/strings.xml` |
| 6 | +3 | −3 | 1 | `app/src/main/res/values-tg/strings.xml` |
| 6 | +3 | −3 | 1 | `app/src/main/res/values-ota/strings.xml` |
| 6 | +3 | −3 | 1 | `app/src/main/res/values-nn/strings.xml` |
| 6 | +3 | −3 | 1 | `app/src/main/res/values-nb/strings.xml` |
| 6 | +3 | −3 | 1 | `app/src/main/res/values-ms/strings.xml` |
| 6 | +3 | −3 | 1 | `app/src/main/res/values-lv/strings.xml` |
| 6 | +3 | −3 | 1 | `app/src/main/res/values-lt/strings.xml` |
| 6 | +3 | −3 | 1 | `app/src/main/res/values-kw/strings.xml` |
| 6 | +3 | −3 | 1 | `app/src/main/res/values-ko/strings.xml` |
| 6 | +3 | −3 | 1 | `app/src/main/res/values-et/strings.xml` |
| 6 | +3 | −3 | 1 | `app/src/debugNoMinify/res/values/strings.xml` |
| 6 | +3 | −3 | 1 | `app/src/debug/res/values/strings.xml` |
| 5 | +5 | −0 | 5 | `app/src/main/java/helium314/keyboard/keyboard/internal/KeyboardState.kt` |
| 5 | +5 | −0 | 2 | `app/src/main/java/helium314/keyboard/latin/settings/Defaults.kt` |
| 5 | +5 | −0 | 2 | `app/src/main/java/helium314/keyboard/keyboard/PointerTracker.java` |
| 5 | +5 | −0 | 1 | `app/src/main/res/layout/main_keyboard_frame.xml` |
| 5 | +5 | −0 | 1 | `app/src/main/jni/NativeFileList.mk` ◂ #40 |
| 4 | +4 | −0 | 3 | `app/src/main/java/helium314/keyboard/keyboard/internal/KeyboardIconsSet.kt` |
| 4 | +4 | −0 | 1 | `app/src/main/java/helium314/keyboard/latin/suggestions/MoreSuggestionsView.kt` |
| 4 | +2 | −2 | 2 | `app/src/main/res/values-gl/strings.xml` |
| 4 | +2 | −2 | 2 | `app/src/main/res/values-fil/strings.xml` |
| 3 | +2 | −1 | 2 | `app/src/main/jni/src/suggest/core/policy/weighting.cpp` ◂ #40 |
| 3 | +2 | −1 | 2 | `app/src/main/java/helium314/keyboard/settings/SettingsContainer.kt` |
| 3 | +2 | −1 | 2 | `app/src/main/java/helium314/keyboard/settings/SettingsActivity.kt` |
| 2 | +1 | −1 | 1 | `build.gradle.kts` |
| 2 | +1 | −1 | 1 | `app/src/main/res/values/donottranslate.xml` |
| 2 | +1 | −1 | 1 | `app/src/main/res/values-zh-rTW/strings.xml` |
| 2 | +1 | −1 | 1 | `app/src/main/res/values-kab/strings.xml` |
| 2 | +1 | −1 | 1 | `app/src/main/res/values-jpr/strings.xml` |
| 2 | +1 | −1 | 1 | `app/src/main/res/mipmap-anydpi-v26/ic_launcher_round.xml` |
| 2 | +1 | −1 | 1 | `app/src/main/res/mipmap-anydpi-v26/ic_launcher.xml` |
| 2 | +1 | −1 | 1 | `app/src/main/java/helium314/keyboard/settings/screens/ColorsScreen.kt` |
| 1 | +1 | −0 | 1 | `app/src/main/java/helium314/keyboard/keyboard/internal/LayoutDirective.java` |

◂ #40 — given back to upstream by the archive.
