# Local typing statistics (F2) — plan

Design: `docs/superpowers/specs/2026-12-18-typing-stats-design.md`, approved 2026-12-18,
**including the sixth counter** (`wordsTyped`), so the F3 comparison has a denominator.

Branch: `feat/typing-stats`, based on `fix/backup-excludes-personal-data` (#23) and not on main,
because the allow-list in that branch's two rules files is what keeps the statistics out of Android's
backup, and is the only thing a test can assert against.

## Order of work

### 1. `stats/TypingStatsStore.kt` — the file

A day is `DayCounts(day: String, swipes, swipesUndone, autocorrectsReverted, snippetsExpanded,
snippetsReverted, wordsTyped)`: a date and seven integers, no strings beyond the `yyyy-MM-dd` key.
`kotlinx-serialization` writes it; already a dependency.

Lives in device-protected `filesDir` as `typing-stats.json` — a file, so the allow-list excludes it
from both the cloud backup and a device transfer without touching either rules file.

Days older than 90 are dropped **at every write**, so the limit is a property of the writer rather
than a pass somebody has to remember to run.

Tests, red first:
- a day older than 90 is dropped, one at exactly 90 is kept
- the serialised form contains no field that can hold text (parse it back and check every value is
  a number or the date key)
- merging a day's counts adds rather than replaces
- a corrupt or truncated file reads as empty rather than throwing

### 2. `stats/TypingStats.kt` — the counters and the gates

An object holding today's counts in memory. Every hook is one `++` and a return; nothing reads or
writes a file on the typing path.

- `onInputStarted(inputType, incognito)` sets one boolean, `counting`. False when
  `InputTypeUtils.isPasswordInputType(inputType)` or incognito.
- `onInputFinished(context)` writes, and is the only ordinary write.
- `swipesUndone` needs the one-slot state the design describes: "the last commit was a gesture and
  nothing has been typed since". Held here, not in `InputLogic`.

Tests, red first:
- nothing is counted while the password gate is set
- nothing is counted while incognito is set
- a backspace-word-delete right after a gesture counts as undone; one after a typed word does not
- a backspace-word-delete two commits after a gesture does not count
- the day rolling over moves counts into a new day rather than adding to yesterday's

### 3. The hooks

`latin/utils/StatsUtils.java`: six empty bodies get one delegating line each. Every method keeps its
signature, and the ones that are handed a word **ignore it** — that is the point the design calls out
and the store test pins down.

`expander/TextExpanderController.kt`: two lines. One in `remember`, which all three expansion paths
call, so one line is one count per expansion; one in `onBackspace`, in the branch where the revert
actually happens.

### 4. `stats/TypingStatsScreen.kt` and `stats/TypingStatsPreference.kt`

Fork-owned, keyed on its own preference so no `SettingsWithoutKey` entry is needed — the trick F1
used. Last seven days as rows, 30- and 90-day totals, and one destructive action behind a
confirmation. `AdvancedScreen.kt` gets one `Setting` and an import.

### 5. Checks

- the unit suite no worse than the branch start, measured first
- `assembleOptimized` builds
- `app/build.gradle.kts` diff empty — no new library
- `AndroidManifest.xml` diff empty — no new permission, and the rules files unchanged
- `InputLogic.java` and `LatinIME.java` diffs empty

## What this plan will not do

Show anything per app, per language or per hour. The assignment asks for days, and anything finer
starts to describe *when* someone typed rather than *how much*, which is a different kind of data to
keep.
